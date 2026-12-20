package harness.tools;

/** Describes the kind of operation an agent tool can perform. */
public enum ToolCapability {
    READ_WORKSPACE,
    READ_GIT,
    WRITE_WORKSPACE,
    DELETE_WORKSPACE,
    RUN_BUILD,
    REQUEST_SCOPE_EXTENSION;

    /**
     * Resolves the capability for a built-in tool by its stable function name.
     * Unknown tools fail closed and must be explicitly classified before registration.
     */
    public static ToolCapability forToolName(String toolName) {
        if (toolName == null || toolName.isBlank()) {
            throw new IllegalArgumentException("Tool name must not be empty");
        }

        return switch (toolName) {
            case "list_directory", "read_file", "search_files", "search_in_files" -> READ_WORKSPACE;
            case "git_status", "git_diff" -> READ_GIT;
            case "create_file", "write_file", "apply_patch" -> WRITE_WORKSPACE;
            case "delete_file" -> DELETE_WORKSPACE;
            case "maven" -> RUN_BUILD;
            case "request_scope_extension" -> REQUEST_SCOPE_EXTENSION;
            default -> throw new IllegalArgumentException("Tool capability is not declared for tool: " + toolName);
        };
    }

    /** Only pure workspace and Git inspection results are eligible for response deduplication. */
    public boolean supportsResultDeduplication() {
        return this == READ_WORKSPACE || this == READ_GIT;
    }
}
