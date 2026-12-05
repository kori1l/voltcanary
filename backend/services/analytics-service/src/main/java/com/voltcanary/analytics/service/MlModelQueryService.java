package com.voltcanary.analytics.service;

import com.voltcanary.analytics.config.MlRegistryProperties;
import com.voltcanary.analytics.domain.MlLifecycleFilter;
import com.voltcanary.analytics.domain.MlModelVersion;
import com.voltcanary.analytics.dto.MlModelVersionDto;
import com.voltcanary.analytics.repository.MlModelVersionRepository;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class MlModelQueryService {

    private final MlModelVersionRepository modelVersionRepository;
    private final MlRegistryProperties registryProperties;
    private final MlDemoModelSeeder demoModelSeeder;
    private final MlModelRegistryResponseMapper mapper;

    @Transactional
    public List<MlModelVersionDto> listModels(UUID accountId) {
        return listModels(accountId, MlLifecycleFilter.DEFAULT);
    }

    @Transactional
    public List<MlModelVersionDto> listModels(UUID accountId, MlLifecycleFilter statusFilter) {
        if (registryProperties.isDemoSeedingEnabled()) {
            demoModelSeeder.ensureDemoModels(accountId);
        }
        MlLifecycleFilter filter = MlLifecycleFilter.orDefault(statusFilter);
        return modelVersionRepository
            .findByAccountIdOrderByCreatedAtDesc(accountId)
            .stream()
            .filter(model -> filter.matchesModel(model.getStatus()))
            .map(mapper::modelResponse)
            .toList();
    }

    public MlModelVersionDto getModel(UUID accountId, UUID modelVersionId) {
        return mapper.modelResponse(findOwnedModel(accountId, modelVersionId));
    }

    MlModelVersion findOwnedModel(UUID accountId, UUID modelVersionId) {
        MlModelVersion model = modelVersionRepository
            .findById(modelVersionId)
            .orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "ML model version not found")
            );
        if (!accountId.equals(model.getAccountId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "ML model version not found");
        }
        return model;
    }
}
