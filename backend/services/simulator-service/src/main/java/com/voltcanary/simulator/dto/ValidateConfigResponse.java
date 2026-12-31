package com.voltcanary.simulator.dto;

import java.util.List;

public record ValidateConfigResponse(boolean valid, List<ValidationError> errors) {}
