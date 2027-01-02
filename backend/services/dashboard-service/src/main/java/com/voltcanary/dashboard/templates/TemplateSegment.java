package com.voltcanary.dashboard.templates;

import com.voltcanary.dashboard.i18n.DashboardMessages;
import java.util.Arrays;
import java.util.List;

/** Kind of business or place for which a template is described. */
enum TemplateSegment {
    CAFE(DashboardMessages.TEMPLATE_SEGMENT_CAFE),
    STORE(DashboardMessages.TEMPLATE_SEGMENT_STORE),
    LAUNDRY(DashboardMessages.TEMPLATE_SEGMENT_LAUNDRY),
    PROPERTY(DashboardMessages.TEMPLATE_SEGMENT_PROPERTY),
    HOME(DashboardMessages.TEMPLATE_SEGMENT_HOME),
    WORKSHOP(DashboardMessages.TEMPLATE_SEGMENT_WORKSHOP),
    IT(DashboardMessages.TEMPLATE_SEGMENT_IT),
    SERVICE(DashboardMessages.TEMPLATE_SEGMENT_SERVICE);

    private final DashboardMessages title;

    TemplateSegment(DashboardMessages title) {
        this.title = title;
    }

    static List<String> titles(TemplateSegment... segments) {
        return Arrays.stream(segments)
            .map(segment -> segment.title.text())
            .toList();
    }
}
