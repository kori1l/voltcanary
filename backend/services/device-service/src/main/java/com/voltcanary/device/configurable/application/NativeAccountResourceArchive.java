package com.voltcanary.device.configurable.application;

import com.voltcanary.device.configurable.port.NativeAccountArchive;
import com.voltcanary.device.service.AccountResourceArchive;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class NativeAccountResourceArchive implements AccountResourceArchive {

    private final NativeAccountArchive resources;

    @Override
    public void archive(UUID accountId) {
        resources.archive(accountId);
    }
}
