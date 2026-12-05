package com.voltcanary.device.configurable.domain;

import com.voltcanary.vcl.VclScalarMethod;
import com.voltcanary.vcl.VclType;
import java.util.List;

/** The native SQL pushdown subset, distinct from the complete VCL scalar registry. */
public final class NativeQueryProfile {

    public static final String PROFILE = "native-live-sql-1";
    public static final String RECORD_ORDER = "SYSTEM_RECORD_ID";
    public static final List<VclScalarMethod> METHODS = List.of(
        VclScalarMethod.EQ,
        VclScalarMethod.NE,
        VclScalarMethod.LT,
        VclScalarMethod.LE,
        VclScalarMethod.GT,
        VclScalarMethod.GE,
        VclScalarMethod.AND,
        VclScalarMethod.OR,
        VclScalarMethod.NOT,
        VclScalarMethod.IS_NULL,
        VclScalarMethod.IS_KNOWN
    );
    public static final List<VclType.Kind> PREDICATE_TYPES = List.of(
        VclType.Kind.BOOLEAN,
        VclType.Kind.INT64,
        VclType.Kind.DECIMAL,
        VclType.Kind.DATE,
        VclType.Kind.INSTANT,
        VclType.Kind.DURATION
    );
    public static final List<VclType.Kind> EQUALITY_TYPES = List.of(
        VclType.Kind.TEXT,
        VclType.Kind.ENUM,
        VclType.Kind.REF
    );

    private NativeQueryProfile() {}

    public static boolean supportsField(VclType.Kind kind) {
        return PREDICATE_TYPES.contains(kind) || EQUALITY_TYPES.contains(kind);
    }
}
