package com.farm.oilpalm.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

@Service
public class WhatsAppClient {
    @Value("${whatsapp.api-url}") private String apiUrl;
    @Value("${whatsapp.token}") private String token;
    @Value("${whatsapp.phone-number-id}") private String phoneNumberId;
    private final RestClient restClient = RestClient.create();

    public void sendText(String to, String text) {
        postMessage(Map.of(
            "messaging_product", "whatsapp",
            "to", to,
            "type", "text",
            "text", Map.of("body", text)
        ));
    }

    public void sendInteractiveButtons(String to, String bodyText, List<ButtonOption> buttons) {
        var actionButtons = buttons.stream()
            .limit(3)
            .map(b -> Map.of(
                "type", "reply",
                "reply", Map.of("id", b.id(), "title", b.title())
            ))
            .toList();

        postMessage(Map.of(
            "messaging_product", "whatsapp",
            "to", to,
            "type", "interactive",
            "interactive", Map.of(
                "type", "button",
                "body", Map.of("text", bodyText),
                "action", Map.of("buttons", actionButtons)
            )
        ));
    }

    public void sendRawPayload(Map<String, Object> payload) {
        postMessage(payload);
    }

    public void uploadAndSendPng(String to, byte[] pngBytes, String filename, String caption) {
        ByteArrayResource resource = new ByteArrayResource(pngBytes) {
            @Override
            public String getFilename() {
                return filename;
            }
        };

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("messaging_product", "whatsapp");
        body.add("type", "image/png");
        body.add("file", resource);

        JsonNode uploadResp = restClient.post()
            .uri(apiUrl + "/" + phoneNumberId + "/media")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.MULTIPART_FORM_DATA)
            .body(body)
            .retrieve()
            .body(JsonNode.class);

        String mediaId = uploadResp.path("id").asText();
        postMessage(Map.of(
            "messaging_product", "whatsapp",
            "to", to,
            "type", "image",
            "image", Map.of("id", mediaId, "caption", caption)
        ));
    }

    public byte[] downloadMedia(String mediaId) {
        JsonNode meta = restClient.get()
            .uri(apiUrl + "/" + mediaId)
            .header("Authorization", "Bearer " + token)
            .retrieve()
            .body(JsonNode.class);
        return restClient.get()
            .uri(meta.path("url").asText())
            .header("Authorization", "Bearer " + token)
            .retrieve()
            .body(byte[].class);
    }

    private void postMessage(Map<String, Object> payload) {
        restClient.post()
            .uri(apiUrl + "/" + phoneNumberId + "/messages")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .body(payload)
            .retrieve()
            .toBodilessEntity();
    }

    public record ButtonOption(String id, String title) {}
}
