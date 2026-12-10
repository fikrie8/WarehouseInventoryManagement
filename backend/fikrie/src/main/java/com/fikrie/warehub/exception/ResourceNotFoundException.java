package com.fikrie.warehub.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

// I create this custom exception so the services(eg. InboundService, OutboundService) have a specific exception type
// to throw when a database record is missing(example : when SKU or ID isn't found)
@ResponseStatus(HttpStatus.NOT_FOUND)
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
