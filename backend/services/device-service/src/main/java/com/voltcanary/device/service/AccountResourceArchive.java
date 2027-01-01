package com.voltcanary.device.service;

import java.util.UUID;

/** Takes the remaining resources of a deleted account out of use. */
public interface AccountResourceArchive {
    void archive(UUID accountId);
}
