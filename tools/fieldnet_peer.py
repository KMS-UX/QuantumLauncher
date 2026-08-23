#!/usr/bin/env python3
"""
FIELD NET peer — a QuantumOS field-net counterpart for a laptop.

WHY THIS EXISTS. The first hardware test of FIELD NET was run against nRF Connect *for Desktop*,
on my recommendation, and it could not scan anything — because nRF Connect for Desktop drives an
external nRF52 dongle over USB and does NOT use a laptop's built-in Bluetooth adapter. That wasted a
hardware pass. This script uses `bleak`, which talks to the adapter the laptop already has on
Windows, macOS and Linux.

It is a CENTRAL, exactly like a generic BLE tool and exactly like an iPhone running nRF Connect:
it scans for the unit, connects, reads the callsign, writes transmissions in, and subscribes to hear
the unit's own. That mirrors the path the Fold 6 is tested against, with the advantage of being
scriptable and repeatable instead of a sequence of taps.

WHAT IT DELIBERATELY DOES NOT DO: advertise. A peripheral role would let the Fold 6 discover and
link to the laptop, which is the half of QuantumOS that the iPhone can never exercise — but `bleak`
has no peripheral support and the platform APIs underneath it diverge sharply. That is a separate
tool, not a flag on this one.

    pip install bleak
    python tools/fieldnet_peer.py                 # scan, link, and TYPE REPLIES (interactive)
    python tools/fieldnet_peer.py --send "hello"  # send one line, then keep listening
    python tools/fieldnet_peer.py --cjk           # send the multi-chunk CJK test, then listen
    python tools/fieldnet_peer.py --listen-only   # never prompt; just watch
    python tools/fieldnet_peer.py --to HQ-6       # address transmissions to one unit

REPLYING WORKS AND IS THE DEFAULT NOW. The first version only transmitted if you passed --send or
--cjk at launch, so running it plain looked like a receive-only tool and the Director reasonably
concluded the laptop could not answer. It always could -- there was just no way to say anything after
the link was up. There is now: it prompts, and each line you type goes back to the unit.

Requires Python 3.9+. On Linux, BlueZ 5.55+.
"""

import argparse
import asyncio
import sys

try:
    from bleak import BleakClient, BleakScanner
except ImportError:  # pragma: no cover - a setup problem, not a runtime one
    sys.exit("bleak is not installed. Run:  pip install bleak")

# Must match :core/FieldLink.kt. The leading segments spell QUANTUMOS in ASCII hex.
SERVICE_UUID = "5155414e-5455-4d4f-5300-0000f1e1d001"
CHAR_INBOUND = "5155414e-5455-4d4f-5300-0000f1e1d002"   # peer -> unit (we write here)
CHAR_OUTBOUND = "5155414e-5455-4d4f-5300-0000f1e1d003"  # unit -> peer (we subscribe here)
CHAR_CALLSIGN = "5155414e-5455-4d4f-5300-0000f1e1d004"  # read-only identity

PROTOCOL = "QOS2"
ACCEPTED = ("QOS2", "QOS1")

# QOS2 added a recipient to the body: <from>|<to>|<text>. "*" is the whole net.
# QOS1 frames are still read, as broadcast -- a protocol with no addressing sent everything to
# everyone, so that is the correct interpretation rather than a courtesy.
BROADCAST = "*"

# The unit negotiates upward, but a peer must never assume it succeeded: 23 is the BLE default and
# 20 is what survives the ATT header. Chunking at the floor is also what exercises the unit's
# multi-chunk reassembly, which is the path most likely to be wrong.
DEFAULT_CHUNK_BYTES = 20

CJK_TEST = "北嶺確認、車両二台、西へ移動中。HQ-6, advise: engage or observe? Holding for orders."


def chunk(callsign: str, text: str, msg_id: int, budget: int = DEFAULT_CHUNK_BYTES,
          recipient: str = BROADCAST):
    """Split a transmission the same way :core/FieldLink.kt does.

    Splits on UTF-8 BYTES and never inside a codepoint — a naive split over characters overruns the
    MTU and can halve a CJK character, which is exactly the bug this test is looking for on the
    other end.

    The header carries the total and the header's own length depends on that total's digit count, so
    the two define each other; settle it by iterating, which converges in two or three passes.
    """
    body = f"{callsign}|{recipient}|{text}".encode("utf-8")
    assumed = 1
    for _ in range(8):
        header = len(PROTOCOL) + 1 + len(str(msg_id)) + 1 + len(str(assumed)) * 2 + 2
        room = max(1, budget - header)
        parts, i = [], 0
        while i < len(body):
            end = min(i + room, len(body))
            # Back off while the next byte is a UTF-8 continuation byte (10xxxxxx).
            while end > i + 1 and end < len(body) and (body[end] & 0xC0) == 0x80:
                end -= 1
            parts.append(body[i:end])
            i = end
        if not parts:
            parts = [b""]
        if len(parts) == assumed:
            return [
                f"{PROTOCOL}:{msg_id}:{n + 1}/{len(parts)}|".encode("utf-8") + p
                for n, p in enumerate(parts)
            ]
        assumed = len(parts)
    raise RuntimeError("chunk count failed to settle")


class Reassembler:
    """Mirror of FieldLinkReassembler, so the laptop can read chunked replies."""

    def __init__(self):
        self.pending = {}

    def accept(self, raw: bytes):
        try:
            text = raw.decode("utf-8")
        except UnicodeDecodeError:
            # A chunk split inside a codepoint arrives here. Reported rather than swallowed: it is
            # precisely the defect this peer exists to catch.
            return ("BAD-UTF8", repr(raw))
        head, sep, body = text.partition("|")
        if not sep:
            return None
        fields = head.split(":")
        if len(fields) != 3 or fields[0] not in ACCEPTED:
            return None
        protocol = fields[0]
        msg_id = fields[1]
        index, _, total = fields[2].partition("/")
        try:
            index, total = int(index), int(total)
        except ValueError:
            return None
        if total == 1:
            return self._split(body, protocol)
        slot = self.pending.setdefault(msg_id, {})
        slot[index] = body
        if len(slot) < total:
            print(f"    ... {len(slot)}/{total}")
            return None
        del self.pending[msg_id]
        return self._split("".join(slot[i] for i in range(1, total + 1)), protocol)

    @staticmethod
    def _split(body: str, protocol: str):
        callsign, sep, rest = body.partition("|")
        if not sep:
            return ("?", BROADCAST, body)
        # The protocol tag decides how the body splits, not its shape. Reading a QOS1 message with
        # QOS2 rules would turn the first bar-separated word of the TEXT into a recipient.
        if protocol == "QOS1":
            return (callsign, BROADCAST, rest)
        to, sep2, text = rest.partition("|")
        if not sep2:
            return (callsign, BROADCAST, rest)
        return (callsign, to, text)


async def converse(client, callsign: str, msg_id: int, recipient: str = BROADCAST) -> None:
    """Prompt for lines and transmit each one, while notifications keep arriving.

    `input()` blocks, which would stall the asyncio loop and stop incoming transmissions from being
    printed while you were mid-sentence -- so it runs in a thread executor and the loop stays free.
    That matters: the whole point of a link is that both ends can talk at once.
    """
    loop = asyncio.get_running_loop()
    dest = "the whole net" if recipient == BROADCAST else recipient
    print(f"Transmitting to {dest}. Type a message and press enter. Blank line to close.")
    while True:
        try:
            line = await loop.run_in_executor(None, lambda: input("> "))
        except (EOFError, KeyboardInterrupt):
            break
        line = line.strip()
        if not line:
            break

        frames = chunk(callsign, line, msg_id, recipient=recipient)
        msg_id = (msg_id + 1) % 1000
        for frame in frames:
            # One write at a time, awaited. BLE permits a single outstanding operation per
            # connection; firing them in a loop without awaiting is what silently dropped every
            # chunk after the first on the Android side.
            await client.write_gatt_char(CHAR_INBOUND, frame, response=True)
        print(f"  -> sent as {len(frames)} frame(s)")


async def main() -> int:
    ap = argparse.ArgumentParser(description="QuantumOS FIELD NET peer (central role).")
    ap.add_argument("--callsign", default="LAPTOP-1", help="this peer's callsign")
    ap.add_argument("--send", metavar="TEXT", help="transmit one line after linking")
    ap.add_argument("--cjk", action="store_true",
                    help="transmit the multi-chunk CJK test line after linking")
    ap.add_argument("--timeout", type=float, default=15.0, help="scan timeout in seconds")
    ap.add_argument("--listen", type=float, default=120.0,
                    help="seconds to stay linked when not interactive")
    ap.add_argument("--to", default=BROADCAST,
                    help="callsign to address transmissions to; default is the whole net")
    ap.add_argument("--listen-only", action="store_true",
                    help="never prompt for input; just watch the link")
    args = ap.parse_args()

    print(f"Scanning for {SERVICE_UUID} ...")
    device = await BleakScanner.find_device_by_filter(
        lambda d, ad: SERVICE_UUID.lower() in [u.lower() for u in (ad.service_uuids or [])],
        timeout=args.timeout,
    )
    if device is None:
        # Every one of these is a real, distinct cause, and they all look identical from here — the
        # same problem the unit's own RADIO REPORT was built to solve on the other end.
        print("No unit found. Check, in order:")
        print("  - FIELD NET is OPEN on the unit (COMMS shows FIELD NET OPEN, not LISTENING)")
        print("  - the unit's RADIO REPORT says CAN ADVERTISE and SERVICE UP")
        print("  - this laptop's Bluetooth is on and the adapter supports BLE")
        print("  - the unit is within a few metres")
        return 1

    print(f"Found {device.address} ({device.name or 'unnamed'}). Connecting ...")
    reassembler = Reassembler()

    def on_notify(_handle, data: bytearray):
        result = reassembler.accept(bytes(data))
        if result is None:
            return
        callsign, to, text = result
        addressed = "" if to == BROADCAST else f" (to {to})"
        print(f"  <- {callsign}{addressed}: {text}")

    async with BleakClient(device) as client:
        # Reading this was broken in the first build: a GATT server must answer reads itself, and
        # the unit never implemented onCharacteristicReadRequest, so this timed out. It is the
        # sharpest single check that the fix landed.
        try:
            raw = await client.read_gatt_char(CHAR_CALLSIGN)
            print(f"Linked to unit callsign: {raw.decode('utf-8', 'replace')}")
        except Exception as exc:
            print(f"!! Could not read the callsign characteristic: {exc}")
            print("   That is the exact defect fixed in round 7. Is this an older build?")

        await client.start_notify(CHAR_OUTBOUND, on_notify)
        print("Subscribed. Listening for transmissions.")

        outgoing = CJK_TEST if args.cjk else args.send
        if outgoing:
            frames = chunk(args.callsign, outgoing, msg_id=1, recipient=args.to)
            print(f"  -> sending {len(frames)} frame(s)")
            for frame in frames:
                # One write at a time, awaited. BLE permits a single outstanding operation per
                # connection; firing them in a loop without awaiting is what silently dropped every
                # chunk after the first on the Android side.
                await client.write_gatt_char(CHAR_INBOUND, frame, response=True)
                print(f"     {frame.decode('utf-8', 'replace')}")

        if args.listen_only:
            print(f"Holding the link for {args.listen:.0f}s. Ctrl-C to stop.")
            try:
                await asyncio.sleep(args.listen)
            except asyncio.CancelledError:
                pass
        else:
            await converse(client, args.callsign, msg_id=2 if outgoing else 1,
                           recipient=args.to)

        await client.stop_notify(CHAR_OUTBOUND)

    print("Link closed.")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(asyncio.run(main()))
    except KeyboardInterrupt:
        print("\nStopped.")
