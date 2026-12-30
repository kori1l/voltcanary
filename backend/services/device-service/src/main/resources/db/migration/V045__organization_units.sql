ALTER TABLE locations ADD CONSTRAINT location_account_key UNIQUE (account_id, id);
ALTER TABLE accounts ADD CONSTRAINT organization_account_key UNIQUE (organization_workspace_id, id);

CREATE TABLE organization_units (
    workspace_id UUID NOT NULL,
    account_id UUID NOT NULL,
    id UUID PRIMARY KEY,
    name VARCHAR(80) NOT NULL CHECK (btrim(name) <> ''),
    parent_id UUID,
    location_id UUID,
    revision BIGINT NOT NULL DEFAULT 1 CHECK (revision > 0),
    UNIQUE (account_id, id),
    CHECK (parent_id IS DISTINCT FROM id),
    FOREIGN KEY (workspace_id, account_id)
        REFERENCES accounts(organization_workspace_id, id),
    FOREIGN KEY (account_id, parent_id)
        REFERENCES organization_units(account_id, id) ON DELETE RESTRICT,
    FOREIGN KEY (account_id, location_id)
        REFERENCES locations(account_id, id) ON DELETE RESTRICT
);
CREATE INDEX organization_units_parent ON organization_units(account_id, parent_id);
