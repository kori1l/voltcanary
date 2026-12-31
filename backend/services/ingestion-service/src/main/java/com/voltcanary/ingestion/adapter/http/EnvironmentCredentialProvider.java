package com.voltcanary.ingestion.adapter.http;

import java.net.URI;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class EnvironmentCredentialProvider implements CredentialProvider {

    private final ConnectorCredentialGrants grants;

    public EnvironmentCredentialProvider(ConnectorCredentialGrants grants) {
        this.grants = grants;
    }

    @Override
    public Optional<URI> endpoint(String reference, UUID accountId, UUID sourceId) {
        var matches = grants
            .getEndpoints()
            .stream()
            .filter(
                entry ->
                    entry.accountId().equals(accountId) &&
                    entry.dataSourceId().equals(sourceId) &&
                    entry.reference().equals(reference)
            )
            .map(ConnectorCredentialGrants.EndpointGrant::endpoint)
            .distinct()
            .toList();
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }

    @Override
    public Optional<String> resolve(String credentialReference, Access access) {
        if (credentialReference == null || credentialReference.isBlank()) {
            return Optional.empty();
        }
        var variables = grants
            .getGrants()
            .stream()
            .filter(grant -> grant.permits(credentialReference, access))
            .map(ConnectorCredentialGrants.Grant::environmentVariable)
            .distinct()
            .toList();
        return variables.size() == 1
            ? Optional.ofNullable(System.getenv(variables.getFirst()))
            : Optional.empty();
    }
}
