package com.voltcanary.aiagent.devicegroup;

import com.voltcanary.aiagent.i18n.AssistantMessages;
import java.util.List;
import java.util.stream.Collectors;

/** Review text built from checked rows, never from a model's description of them. */
final class DeviceGroupReviewText {

    private static final String LINE = "\n";

    private DeviceGroupReviewText() {}

    static String explanation(List<DeviceGroupCheck.Checked> rows) {
        long ready = rows.stream().filter(DeviceGroupCheck.Checked::ready).count();
        String counts = AssistantMessages.DEVICE_GROUP_COUNTS.text().formatted(
            rows.size(),
            ready,
            rows.size() - ready
        );
        String problems = problems(rows);
        return problems.isEmpty() ? counts : counts + LINE + problems;
    }

    static String corrections(List<DeviceGroupCheck.Checked> rows) {
        return AssistantMessages.DEVICE_GROUP_NONE_READY.text() + LINE + problems(rows);
    }

    static String description(DeviceGroupCheck.Checked checked) {
        var row = checked.row();
        String text = AssistantMessages.DEVICE_GROUP_ROW_DESCRIPTION.text().formatted(
            row.number(),
            checked.type()
        );
        String protocol = row.value(DeviceGroupColumn.PROTOCOL);
        if (protocol.isEmpty()) {
            return text;
        }
        return (
            text +
            " " +
            AssistantMessages.DEVICE_GROUP_ROW_SOURCE.text().formatted(
                row.value(DeviceGroupColumn.EXTERNAL_ID),
                protocol,
                row.value(DeviceGroupColumn.ENDPOINT)
            )
        );
    }

    private static String problems(List<DeviceGroupCheck.Checked> rows) {
        return rows
            .stream()
            .filter(checked -> !checked.ready())
            .map(DeviceGroupReviewText::problem)
            .collect(Collectors.joining(LINE));
    }

    private static String problem(DeviceGroupCheck.Checked checked) {
        String reason = checked.row().omitted()
            ? AssistantMessages.DEVICE_GROUP_ROW_OMITTED.text()
            : checked
                  .issues()
                  .stream()
                  .map(DeviceGroupIssue::text)
                  .collect(Collectors.joining("; "));
        return AssistantMessages.DEVICE_GROUP_ROW_PROBLEM.text().formatted(
            checked.row().number(),
            checked.row().value(DeviceGroupColumn.NAME),
            reason
        );
    }
}
