package com.h1161.driver.input

import com.h1161.driver.protocol.PenReport

/**
 * Translates PenReport streams into pointer movement and click actions.
 */
class PointerEngine(
    private val mapper: CoordinateMapper,
    var mode: CoordinateMapper.Mode = CoordinateMapper.Mode.ABSOLUTE
) {
    fun process(report: PenReport): CoordinateMapper.ScreenPoint {
        return mapper.mapAbsolute(report.x, report.y)
    }
}
