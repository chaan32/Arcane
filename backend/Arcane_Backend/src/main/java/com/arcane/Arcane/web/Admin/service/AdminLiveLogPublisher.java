package com.arcane.Arcane.web.Admin.service;

import com.arcane.Arcane.common.Logging.ReadableActivityLog;
import com.arcane.Arcane.web.Admin.service.AdminDashboardService.LogServer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class AdminLiveLogPublisher {
    private static final int MAX_TAIL_BYTES = 32 * 1024;
    private static final int MAX_LINES = 200;

    private final AdminDashboardService dashboard;
    private final SimpUserRegistry users;
    private final SimpMessagingTemplate messaging;
    private final EnumMap<LogServer, PublishedLog> published = new EnumMap<>(LogServer.class);

    @Scheduled(fixedDelay = 1000)
    public void publishChangedLogs() {
        for (LogServer server : LogServer.values()) {
            String destination = "/sub/admin/logs/" + server.name();
            Set<Subscriber> subscribers = users.findSubscriptions(sub -> destination.equals(sub.getDestination()))
                    .stream()
                    .map(sub -> new Subscriber(sub.getSession().getId(), sub.getId()))
                    .collect(Collectors.toUnmodifiableSet());
            if (subscribers.isEmpty()) {
                published.remove(server);
                continue;
            }

            try {
                Optional<Path> current = dashboard.currentLogFile(server);
                if (current.isEmpty()) continue;
                Path path = current.get();
                BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
                var changed = new PublishedLog(path, attributes, subscribers);
                if (changed.equals(published.get(server))) continue;

                List<String> lines = readTail(path);
                String source = server.name().toLowerCase(Locale.ROOT);
                var activities = lines.stream().map(line -> ReadableActivityLog.parse(line, source))
                        .flatMap(Optional::stream).toList();
                messaging.convertAndSend(destination, new LogTail(path.getFileName().toString(), lines, activities));
                published.put(server, changed);
            } catch (IOException | RuntimeException error) {
                log.debug("Could not publish live log for {}", server, error);
            }
        }
    }

    static List<String> readTail(Path path) throws IOException {
        try (var file = FileChannel.open(path)) {
            long size = file.size();
            long start = Math.max(0, size - MAX_TAIL_BYTES);
            file.position(start);
            ByteBuffer buffer = ByteBuffer.allocate((int) (size - start));
            while (buffer.hasRemaining() && file.read(buffer) > 0) {
                // Keep reading until the bounded buffer or the file is exhausted.
            }
            String tail = new String(buffer.array(), 0, buffer.position(), StandardCharsets.UTF_8);
            if (start > 0) {
                tail = tail.substring(tail.indexOf('\n') + 1);
            }
            int completeEnd = tail.lastIndexOf('\n') + 1;
            List<String> lines = tail.substring(0, completeEnd).lines().toList();
            return lines.subList(Math.max(0, lines.size() - MAX_LINES), lines.size());
        }
    }

    private record Subscriber(String sessionId, String subscriptionId) {}

    private record PublishedLog(Path path, long size, java.nio.file.attribute.FileTime modifiedAt, Object fileKey,
                                Set<Subscriber> subscribers) {
        private PublishedLog(Path path, BasicFileAttributes attrs, Set<Subscriber> subscribers) {
            this(path, attrs.size(), attrs.lastModifiedTime(), attrs.fileKey(), subscribers);
        }
    }

    public record LogTail(String fileName, List<String> lines, List<ReadableActivityLog.Entry> activities) {}
}
