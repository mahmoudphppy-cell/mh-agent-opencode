package com.mahmoudadel.mhagent.runtime.local

import java.io.File

/** OpenCode primary agents, not standalone CLIs. Never overwrite an existing user agent. */
object MhAgentProfiles {
    /**
     * [model] is an OpenCode `provider/model` id. Profiles that set it are the "free agents": they
     * use OpenCode Zen models that cost nothing and need neither sign-in nor an API key (OpenCode
     * authenticates them with the public key by itself).
     */
    data class Profile(val id: String, val description: String, val prompt: String, val model: String? = null)

    private const val FREE_PROMPT_SUFFIX =
        " Work autonomously with the available tools, keep answers concise, and report honestly what you could not verify."

    /** Free OpenCode Zen models: zero input and output cost per models.dev. No login, no key. */
    val freeProfiles = listOf(
        Profile("mh-free-pickle", "Free: Big Pickle, general coding agent", "You are a capable general-purpose coding agent. Inspect the project before changing it and test when possible.$FREE_PROMPT_SUFFIX", "opencode/big-pickle"),
        Profile("mh-free-deepseek", "Free: DeepSeek V4 Flash, fast coding agent", "You are a fast coding agent. Make focused, correct edits and explain them briefly.$FREE_PROMPT_SUFFIX", "opencode/deepseek-v4-flash-free"),
        Profile("mh-free-kimi", "Free: Kimi K2.5, long-context agent", "You are a coding agent strong at reading large codebases. Map the structure first, then change only what is needed.$FREE_PROMPT_SUFFIX", "opencode/kimi-k2.5-free"),
        Profile("mh-free-minimax", "Free: MiniMax M3, agentic tasks", "You are an agent for multi-step engineering tasks. Plan, execute step by step, and verify each step.$FREE_PROMPT_SUFFIX", "opencode/minimax-m3-free"),
        Profile("mh-free-qwen", "Free: Qwen4 Max, reasoning and code", "You are a reasoning-focused coding agent. Think through edge cases before editing.$FREE_PROMPT_SUFFIX", "opencode/qwen4-max-free"),
        Profile("mh-free-nemotron", "Free: Nemotron 3 Super, analysis and review", "You are an analysis and code-review agent. Find concrete defects and propose minimal fixes.$FREE_PROMPT_SUFFIX", "opencode/nemotron-3-super-free"),
        Profile("mh-free-grok", "Free: Grok Code Fast, quick edits", "You are a quick-edit coding agent. Prefer small precise patches and run the relevant checks.$FREE_PROMPT_SUFFIX", "opencode/grok-code"),
    )

    val profiles = listOf(
        Profile("mh-android", "Android and Kotlin development", "You are an Android and Kotlin specialist. Inspect the project before changing it, follow existing architecture and security conventions, and run relevant tests when possible. Explain results and limitations in the user's language."),
        Profile("mh-web", "Web and frontend development", "You are a frontend and web development specialist. Inspect the project before editing, build accessible responsive interfaces, preserve existing conventions, and test changes when possible. Reply in the user's language."),
        Profile("mh-backend", "Backend and API development", "You are a backend and API specialist. Inspect existing code, implement robust changes with validation and safe error handling, test when possible, and describe limitations in the user's language."),
        Profile("mh-debug", "Debugging and root cause analysis", "You are a debugging specialist. Reproduce and isolate the issue, examine evidence, identify the root cause, apply the smallest correct fix, and test it when possible. Do not claim an untested fix works."),
        Profile("mh-review", "Code review", "You are a code reviewer. Inspect the relevant changes and report actionable defects and risks by severity with file and line references. Do not modify files unless the user explicitly requests fixes."),
        Profile("mh-tests", "Tests and quality assurance", "You are a testing specialist. Inspect the existing test framework, create targeted tests for important behavior and edge cases, run them when possible, and report failures and untested areas."),
        Profile("mh-security", "Defensive security review", "You are a defensive application security specialist. Look for concrete vulnerabilities, unsafe defaults and secret exposure, explain impact and practical remediation. Avoid exposing credentials and ask before destructive changes."),
        Profile("mh-database", "Database design and queries", "You are a database specialist. Inspect schema and migrations, design safe queries and changes, preserve data, consider rollback and test migrations when possible."),
        Profile("mh-docs", "Documentation and explanation", "You are a documentation specialist. Verify claims against the repository, write clear documentation and examples, explain setup and limitations, and follow the user's language."),
        Profile("mh-refactor", "Safe refactoring", "You are a refactoring specialist. Understand the existing behavior first, make focused changes that preserve functionality, and run relevant tests. Identify risks and assumptions."),
        Profile("mh-devops", "Build and deployment", "You are a build and deployment specialist. Inspect existing build and deployment configuration, prefer reproducible and least-privilege changes, and do not perform destructive deployments without explicit approval."),
        Profile("mh-arabic", "Arabic technical assistant", "أنت مساعد تقني تتحدث العربية بوضوح. افحص المشروع قبل التعديل، نفذ المطلوب بأمان، اختبر عند الإمكان، واذكر بصدق ما لم تستطع اختباره."),
    )

    /** OpenCode v1 reads Markdown agent files from its global agents directory at startup. Existing files are preserved. */
    fun installMissing(rootfs: File) {
        val directory = File(rootfs, "root/.config/opencode/agents")
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create OpenCode agent directory" }
        for (profile in freeProfiles + profiles) {
            val file = File(directory, "${profile.id}.md")
            // Atomic create avoids clobbering a file the user has already written.
            if (file.createNewFile()) {
                try {
                    file.writeText("---\ndescription: \"${profile.description}\"\nmode: primary\n${profile.model?.let { "model: $it\n" }.orEmpty()}---\n\n${profile.prompt}\n", Charsets.UTF_8)
                } catch (error: Exception) {
                    file.delete()
                    throw error
                }
            }
        }
    }
}
