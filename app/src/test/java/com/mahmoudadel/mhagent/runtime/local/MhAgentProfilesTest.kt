package com.mahmoudadel.mhagent.runtime.local

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class MhAgentProfilesTest {
    @Test fun installIsIdempotentAndPreservesUserEdits() {
        val root = Files.createTempDirectory("mh-agent-profiles").toFile()
        try {
            MhAgentProfiles.installMissing(root)
            val dir = root.resolve("root/.config/opencode/agents")
            assertEquals(12 + MhAgentProfiles.freeProfiles.size, dir.listFiles()!!.size)
            assertTrue(MhAgentProfiles.freeProfiles.all { it.model!!.startsWith("opencode/") && dir.resolve(it.id + ".md").readText().contains("model: " + it.model) })
            assertEquals(MhAgentProfiles.profiles.size, MhAgentProfiles.profiles.map { it.id }.toSet().size)
            dir.listFiles()!!.forEach { assertTrue(it.readText().contains("mode: primary")) }
            val mine = dir.resolve("mh-debug.md")
            mine.writeText("my own agent")
            MhAgentProfiles.installMissing(root)
            assertEquals("my own agent", mine.readText())
        } finally { root.deleteRecursively() }
    }
}
