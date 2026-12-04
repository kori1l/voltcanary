package com.voltcanary.device.controller;

import com.voltcanary.device.domain.MaintenanceStatusFilter;
import java.beans.PropertyEditorSupport;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.InitBinder;

@ControllerAdvice(
    assignableTypes = { MaintenanceWindowController.class, MaintenanceOperationController.class }
)
final class MaintenanceFilterBinding {

    @InitBinder
    void bind(WebDataBinder binder) {
        binder.registerCustomEditor(
            MaintenanceStatusFilter.class,
            new PropertyEditorSupport() {
                @Override
                public void setAsText(String value) {
                    setValue(MaintenanceStatusFilter.parse(value));
                }
            }
        );
    }
}
