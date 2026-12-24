package com.arcane.Arcane.monitoring.test.waiting_api;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.UUID;

@RestController
@Profile("waiting-demo")
@RequestMapping("/api/waiting")
@RequiredArgsConstructor
public class WaitingController {
    private final WaitingService waiting;

    @PostMapping
    public ResponseEntity<WaitingService.Ticket> register(@Valid @RequestBody WaitingRequest request) {
        var ticket = waiting.register(request.phone());
        var location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(ticket.id()).toUri();
        return ResponseEntity.created(location).body(ticket);
    }

    @GetMapping("/{id}")
    public WaitingService.Ticket get(@PathVariable UUID id) {
        return waiting.find(id);
    }
}
