package com.example.sample.controller;

import com.example.sample.dto.OrderRequest;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/camel-orders")
public class CamelOrderController {

    static class DummyProducer {
        public void sendBody(String endpointUri, Object body) {}
    }

    private final DummyProducer producerTemplate = new DummyProducer();

    @PostMapping
    @Operation(summary = "Dispatch Order via Camel")
    public ResponseEntity<Void> dispatchOrder(@Valid @RequestBody OrderRequest request) {
        producerTemplate.sendBody("direct:create-order", request);
        return null;
    }
}
