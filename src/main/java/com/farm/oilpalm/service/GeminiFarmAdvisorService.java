package com.farm.oilpalm.service;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

@Service
public class GeminiFarmAdvisorService {
    @Value("${gemini.api-key}") private String apiKey;
    @Value("${gemini.model}") private String model;
    private final RestClient restClient = RestClient.create();

    public String processFarmerInput(String textInput, byte[] mediaBytes, String mimeType, String farmContext) {
        String prompt = """
            You are 'ఆయిల్ పామ్ మిత్ర', an agronomist for an oil palm farm in Ampapuram, AP (2.65 acres, 210 palms, July 2023, Black Soil, Basin irrigation, Patanjali 2km).
            Rates: Urea ₹330/45kg, MgSO4 ₹1530/50kg, MOP ₹1750/50kg, Potassium Humate ₹70/kg.
            Ledger: %s
            Reply in simple Telugu. If reporting fertilizer, watering, harvest, or issue, include JSON at top inside ```json ... ```:
            {"action":"FERTILIZER|IRRIGATION|HARVEST|OBSERVATION|QUERY","fertilizers":[{"type":"UREA|MOP|SSP|MAGNESIUM|BORON|POTASSIUM_HUMATE|MANURE","bags":2.5,"kg":112.5}],"irrigated":false,"harvestTons":0.0,"observationNote":""}
            Note: MgSO4 (476g), Boron (70g), SSP (9 bags) are complete until June 2027. Focus next splits on MOP + Urea + 15g/plant (3.5kg) Potassium Humate 20 days after MgSO4.
            Farmer: %s
            """.formatted(farmContext, textInput == null ? "(Media attached)" : textInput);
        List<Map<String, Object>> parts = new ArrayList<>();
        parts.add(Map.of("text", prompt));
        if (mediaBytes != null && mimeType != null) {
            parts.add(Map.of("inline_data", Map.of("mime_type", mimeType, "data", Base64.getEncoder().encodeToString(mediaBytes))));
        }
        String url = "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent?key=" + apiKey;
        JsonNode response = restClient.post().uri(url).contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("contents", List.of(Map.of("parts", parts)))).retrieve().body(JsonNode.class);
        return response.path("candidates").get(0).path("content").path("parts").get(0).path("text").asText();
    }
}
