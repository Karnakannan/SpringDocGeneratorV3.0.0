package com.example.springdocgen.model;

import java.util.List;

public record CamelRouteChain(
        String entryRouteId,
        String entryPoint,
        List<String> fullFlow,
        List<String> terminalDestinations,
        List<String> externalSystems,
        List<String> aggregatedSteps
) {}
