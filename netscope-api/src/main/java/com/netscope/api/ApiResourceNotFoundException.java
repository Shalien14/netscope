package com.netscope.api;

public final class ApiResourceNotFoundException extends RuntimeException {
    private final String resourceName;

    public ApiResourceNotFoundException(String resourceName) {
        super(resourceName + " was not found");
        this.resourceName = resourceName;
    }

    public String resourceName() {
        return resourceName;
    }
}
