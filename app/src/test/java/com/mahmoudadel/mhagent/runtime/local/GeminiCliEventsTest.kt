package com.mahmoudadel.mhagent.runtime.local
import org.junit.Assert.assertEquals
import org.junit.Test
class GeminiCliEventsTest {
    @Test fun `actual streaming messages do not echo user text`() {
        assertEquals(GeminiCliEvents.Event.Other, GeminiCliEvents.parse("""{"type":"message","role":"user","content":"hello"}"""))
        assertEquals(GeminiCliEvents.Event.Text("أهلاً"), GeminiCliEvents.parse("""{"type":"message","role":"assistant","content":"أهلاً","delta":true}"""))
        assertEquals(GeminiCliEvents.Event.Init("abc"), GeminiCliEvents.parse("""{"type":"init","session_id":"abc"}"""))
        assertEquals(GeminiCliEvents.Event.Result("success"), GeminiCliEvents.parse("""{"type":"result","status":"success"}"""))
        assertEquals(GeminiCliEvents.Event.ToolFailure("not allowed"), GeminiCliEvents.parse("""{"type":"tool_result","status":"error","output":"not allowed"}"""))
    }
    @Test fun `bad and irrelevant output does not crash`() {
        assertEquals(GeminiCliEvents.Event.Other, GeminiCliEvents.parse("not json"))
        assertEquals(GeminiCliEvents.Event.Other, GeminiCliEvents.parse("""{"type":"unrecognized"}"""))
    }
}
