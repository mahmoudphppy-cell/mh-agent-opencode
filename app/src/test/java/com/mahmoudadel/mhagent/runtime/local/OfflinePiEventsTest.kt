package com.mahmoudadel.mhagent.runtime.local
import org.junit.Assert.assertEquals
import org.junit.Test
class OfflinePiEventsTest {
    @Test fun `reads delta and tool events without repeating snapshots`() {
        assertEquals("text" to "Hello", PiEvents.parse("""{"type":"message_update","assistantMessageEvent":{"type":"text_delta","delta":"Hello"}}"""))
        assertEquals("tool" to "write", PiEvents.parse("""{"type":"tool_execution_start","toolName":"write"}"""))
        assertEquals("error" to "Tool failed", PiEvents.parse("""{"type":"tool_execution_end","isError":true}"""))
        assertEquals("fatal" to "bad model", PiEvents.parse("""{"type":"message_end","message":{"role":"assistant","stopReason":"error","errorMessage":"bad model"}}"""))
        assertEquals(null, PiEvents.parse("""{"type":"agent_end"}"""))
        assertEquals(null, PiEvents.parse("bad json"))
    }
}
