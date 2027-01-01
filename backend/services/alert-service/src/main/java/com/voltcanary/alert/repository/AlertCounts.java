package com.voltcanary.alert.repository;

import com.voltcanary.alert.domain.Alert;
import java.util.Map;
import org.springframework.data.jpa.domain.Specification;

public interface AlertCounts {
    /** Counts the matching alerts for each value of the field, with the value as text. */
    Map<String, Long> countBy(String field, Specification<Alert> filter);
}
