package com.voltcanary.device.configurable.application;

import com.voltcanary.device.configurable.port.NativeAccountArchive;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class NativeAccountResourceArchive {

    private final NativeAccountArchive resources;

    public void archive(UUID accountId) {
        resources.archive(accountId);
    }
}
