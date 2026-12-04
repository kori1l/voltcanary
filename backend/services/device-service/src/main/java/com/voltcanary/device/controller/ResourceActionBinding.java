package com.voltcanary.device.controller;

import com.voltcanary.common.security.ResourceAction;
import java.beans.PropertyEditorSupport;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.InitBinder;

@ControllerAdvice(assignableTypes = WorkspaceResourceController.class)
public final class ResourceActionBinding {

    @InitBinder
    public void resourceAction(WebDataBinder binder) {
        binder.registerCustomEditor(
            ResourceAction.class,
            new PropertyEditorSupport() {
                @Override
                public void setAsText(String value) {
                    setValue(ResourceAction.fromWire(value));
                }
            }
        );
    }
}
