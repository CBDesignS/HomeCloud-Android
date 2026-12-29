package com.cbdesigns.homecloud

import org.junit.Assert.assertEquals
import org.junit.Test

class LargeTransferTest {
    @Test fun fallbackSharesOneBudgetAcrossRules() {
        assertEquals(480000L, ordinaryWorkBudget(0))
        assertEquals(1000L, ordinaryWorkBudget(479000))
        assertEquals(0L, ordinaryWorkBudget(480000))
        assertEquals(0L, ordinaryWorkBudget(600000))
    }
}
