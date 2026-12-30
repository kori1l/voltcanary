CREATE TABLE organization_capabilities (
    workspace_id UUID NOT NULL,
    account_id UUID NOT NULL,
    user_id UUID NOT NULL,
    capability VARCHAR(32) NOT NULL CHECK (capability IN
        ('EQUIPMENT','SOURCES','DASHBOARDS','RULES','DELIVERY')),
    PRIMARY KEY (workspace_id, user_id, capability),
    FOREIGN KEY (workspace_id, account_id) REFERENCES accounts(organization_workspace_id, id)
);
