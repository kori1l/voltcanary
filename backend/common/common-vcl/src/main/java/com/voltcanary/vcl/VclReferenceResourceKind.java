package com.voltcanary.vcl;

/** Resource vocabulary admitted by VCL; authorization remains with each resource owner. */
public enum VclReferenceResourceKind {
    DEVICE,
    SOURCE,
    LOCATION,
    VARIABLE,
    SCHEDULE,
    OPERATIONAL_FACT,
    SPATIAL_FEATURE,
}
