package com.riseup.alarm

import org.junit.Assert.assertEquals
import org.junit.Test

class AppConfigTest {
    @Test
    fun constants_matchSpecification() {
        assertEquals("Riseup", AppConfig.APP_NAME)
        assertEquals(3, AppConfig.MAX_MISSIONS)
        assertEquals(30, AppConfig.PREP_MAX_MINUTES)
        assertEquals(10, AppConfig.PREP_DEFAULT_MINUTES)
        assertEquals(60, AppConfig.MONITOR_DEFAULT_MINUTES)
        assertEquals(10, AppConfig.TL_PREP_MIN)
        assertEquals(120, AppConfig.TL_START_WINDOW_SEC)
        assertEquals(30, AppConfig.TL_MIN_DEFAULT)
    }
}
