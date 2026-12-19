package com.farm.oilpalm.service;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import java.util.List;
import java.util.Map;

@Service
public class WhatsAppClient {
    @Value("${whatsapp.api-url}") private String apiUrl;
    @Value("${whatsapp.token}") private String token;
    @Value("${whatsapp.phone-number-id}") private String phoneNumberId;
    private final RestClient restClient = RestClient.create();

    public void sendText(String to, String text) {
        postMessage(Map.of("messaging_product", "whatsapp", "to", to, "type", "text", "text", Map.of("body", text)));
    }
    public void sendInteractiveButtons(String to, String bodyText, List<ButtonOption> buttons) {
        List<Map<String, Object>> actionButtons = buttons.stream().limit(3)
            .map(b -> Map.<String, Object>of("type", "reply", "reply", Map.of("id", b.id(), "title", b.title()))).toList();
        postMessage(Map.of("messaging_product", "whatsapp", "to", to, "type", "interactive",
            "interactive", Map.of("type", "button", "body", Map.of("text", bodyText), "action", Map.of("buttons", actionButtons))));
    }
    public byte[] downloadMedia(String mediaId) {
        JsonNode meta = restClient.get().uri(apiUrl + "/" + mediaId).header("Authorization", "Bearer " + token).retrieve().body(JsonNode.class);
        return restClient.get().uri(meta.path("url").asText()).header("Authorization", "Bearer " + token).retrieve().body(byte[].class);
    }
    private void postMessage(Map<String, Object> payload) {
        restClient.post().uri(apiUrl + "/" + phoneNumberId + "/messages").header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON).body(payload).retrieve().toBodilessEntity();
    }
    public record ButtonOption(String id, String title) {}
}
