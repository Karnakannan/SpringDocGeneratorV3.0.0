package com.example.springdocgen.controller;

import com.example.springdocgen.dto.GenerateRequest;
import com.example.springdocgen.dto.GenerateResponse;
import com.example.springdocgen.service.DocGenerationService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/docs")
public class DocGeneratorController {

    private final DocGenerationService generationService;

    public DocGeneratorController(DocGenerationService generationService) {
        this.generationService = generationService;
    }

    @PostMapping("/generate")
    public ResponseEntity<GenerateResponse> generateDocumentation(@Valid @RequestBody GenerateRequest request) {
        GenerateResponse response = generationService.generate(request);
        return ResponseEntity.ok(response);
    }
}
