package com.arcane.Arcane.common.Filter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

public class GameNameSanitizerRequestWrapper extends HttpServletRequestWrapper {

    private final String modifiedBody;

    public GameNameSanitizerRequestWrapper(HttpServletRequest request) throws IOException {
        super(request);

        String body = new BufferedReader(new InputStreamReader(request.getInputStream(), StandardCharsets.UTF_8))
                .lines().collect(Collectors.joining("\n"));
        this.modifiedBody = trimGameName(body);
    }

    private String trimGameName(String body) throws IOException {
        if (body.isBlank()) return body;
        ObjectMapper mapper = new ObjectMapper();
        try {
            if (mapper.readTree(body) instanceof ObjectNode object && object.path("gameName").isTextual()) {
                object.put("gameName", object.path("gameName").textValue().replace(" ", ""));
                return mapper.writeValueAsString(object);
            }
            return body;
        } catch (JsonProcessingException malformed) {
            // Let Spring MVC report invalid JSON through its normal request error handler.
            return body;
        }
    }

    @Override
    public ServletInputStream getInputStream() {
        ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(modifiedBody.getBytes(StandardCharsets.UTF_8));

        return new ServletInputStream() {
            @Override public boolean isFinished() { return byteArrayInputStream.available() == 0; }
            @Override public boolean isReady() { return true; }
            @Override public void setReadListener(ReadListener listener) {}
            @Override public int read() { return byteArrayInputStream.read(); }
        };
    }

    @Override
    public BufferedReader getReader() {
        return new BufferedReader(new InputStreamReader(this.getInputStream(), StandardCharsets.UTF_8));
    }
}