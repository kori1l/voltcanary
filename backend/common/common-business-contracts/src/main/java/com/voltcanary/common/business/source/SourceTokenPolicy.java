package com.voltcanary.common.business.source;

/** Opaque source token generation and lookup contract. */
public final class SourceTokenPolicy {

    public static final int ENTROPY_BYTES = 32;
    public static final int LOOKUP_PREFIX_CHARACTERS = 16;
    public static final String TOKEN_PREFIX = "vc_src_live_";
    public static final String DIGEST_ALGORITHM = "SHA-256";

    private SourceTokenPolicy() {}
}
