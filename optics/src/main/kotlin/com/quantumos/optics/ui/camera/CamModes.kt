package com.quantumos.optics.ui.camera

enum class DialMode(val label: String, val desc: String) {
    EXP("EXP", "EXPOSURE PARAMETERS"),
    AST("AST", "ASTRONOMICAL ALIGN"),
    NAV("NAV", "GPS NAVIGATION"),
    SYS("SYS", "SPOOL STORAGE")
}

enum class ReticleStyle {
    CORNERS, CROSSHAIR, GRID, MINIMAL
}
