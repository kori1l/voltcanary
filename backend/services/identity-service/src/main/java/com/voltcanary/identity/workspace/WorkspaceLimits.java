package com.voltcanary.identity.workspace;

final class WorkspaceLimits {

    static final int REVISION_INCREMENT = 1;
    static final int MAX_WORKSPACES_PER_USER = 20;
    static final int MAX_LISTED_WORKSPACES = 100;
    static final int MAX_WORKSPACE_MEMBERS = 200;
    static final int MAX_TEAM_MEMBERS = 200;
    static final int MAX_TEAMS = 100;
    static final int MAX_NAME_LENGTH = 80;
    static final int MAX_AUDIT_ENTRIES = 100;

    private WorkspaceLimits() {}
}
