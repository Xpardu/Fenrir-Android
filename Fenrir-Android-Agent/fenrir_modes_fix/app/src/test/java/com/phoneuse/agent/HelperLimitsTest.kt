package com.phoneuse.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class HelperLimitsTest {
    @Test fun delegatedWorkHasNoFifteenOrThirtyStepCutoff() {
        assertEquals(Int.MAX_VALUE, Helper.DEFAULT_STEPS)
        assertEquals(Int.MAX_VALUE, Helper.MAX_STEPS)
    }
}
