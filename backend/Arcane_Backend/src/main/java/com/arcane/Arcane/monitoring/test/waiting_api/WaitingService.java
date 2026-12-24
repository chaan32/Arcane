package com.arcane.Arcane.monitoring.test.waiting_api;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@Profile("waiting-demo")
public class WaitingService {
    private final Set<String> registeredPhones = new HashSet<>();
    private final Map<UUID, Ticket> tickets = new HashMap<>();

    public synchronized Ticket register(String phone) {
        if (!registeredPhones.add(phone.trim())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 대기 등록된 연락처입니다.");
        }
        UUID id = UUID.randomUUID();
        Ticket ticket = new Ticket(id, tickets.size() + 1);
        tickets.put(id, ticket);
        return ticket;
    }

    public synchronized Ticket find(UUID id) {
        Ticket ticket = tickets.get(id);
        if (ticket == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "대기 번호를 찾을 수 없습니다.");
        }
        return ticket;
    }

    public record Ticket(UUID id, int position) {}
}
