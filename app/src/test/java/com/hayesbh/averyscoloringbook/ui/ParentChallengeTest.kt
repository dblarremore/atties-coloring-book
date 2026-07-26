package com.hayesbh.averyscoloringbook.ui

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParentChallengeTest {
    @Test
    fun generatedChallengesUseDistinctTwoDigitNumbers() {
        val random = Random(20260726)

        repeat(1_000) {
            val challenge = createParentChallenge(random)

            assertTrue(challenge.first in 10..99)
            assertTrue(challenge.second in 10..99)
            assertNotEquals(challenge.first, challenge.second)
        }
    }

    @Test
    fun onlyTheLargerNumberPasses() {
        val challenge = ParentChallenge(first = 42, second = 87)

        assertEquals(87, challenge.largerNumber)
        assertTrue(challenge.accepts(87))
        assertFalse(challenge.accepts(42))
    }

    @Test(expected = IllegalArgumentException::class)
    fun equalNumbersAreRejected() {
        ParentChallenge(first = 55, second = 55)
    }
}
