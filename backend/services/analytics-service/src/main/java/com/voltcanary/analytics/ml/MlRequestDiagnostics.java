package com.voltcanary.analytics.ml;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;

/** Class names only: exception messages may contain HTTP bodies or credentials. */
final class MlRequestDiagnostics {

    private MlRequestDiagnostics() {}

    static String causes(Throwable failure) {
        var names = new ArrayList<String>();
        var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        for (
            Throwable cause = failure;
            cause != null && names.size() < 6 && seen.add(cause);
            cause = cause.getCause()
        ) {
            names.add(cause.getClass().getSimpleName());
        }
        return String.join("/", names);
    }
}
