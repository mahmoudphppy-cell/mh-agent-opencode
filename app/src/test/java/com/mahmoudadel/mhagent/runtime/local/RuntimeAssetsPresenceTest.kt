package com.mahmoudadel.mhagent.runtime.local

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Catch asset renames that otherwise compile but fail while installing on a device. */
class RuntimeAssetsPresenceTest {
    @Test fun installerAssetsAreBundledUnderTheNamesTheInstallerUses() {
        val assets = File("src/main/assets")
        assertTrue("Missing agent context asset", File(assets, MH_AGENT_AGENT_CONTEXT_ASSET).isFile)
        listOf(
            "scripts/mh-agent-claude-permission-hook.sh",
            "scripts/android-vision.sh", "scripts/android-screenshot.sh", "scripts/android-instrument.sh",
            "scripts/android-app.sh", "scripts/android-build-setup.sh",
            "scripts/mhagent-browser-mcp.py", "scripts/mhagent-schedule-mcp.py",
            "local-runtime-manifest.json",
        ).forEach { assertTrue("Missing installer asset: $it", File(assets, it).isFile) }
    }
}
