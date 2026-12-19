package com.farm.oilpalm.service;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class WeatherService {
    private final RestClient restClient = RestClient.create();
    public WeatherForecast getForecast(double lat, double lon) {
        try {
            String url = "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon + "&daily=precipitation_sum,temperature_2m_max&timezone=auto&forecast_days=3";
            JsonNode root = restClient.get().uri(url).retrieve().body(JsonNode.class);
            JsonNode precip = root.path("daily").path("precipitation_sum");
            double todayRain = precip.get(0).asDouble();
            double next48hRain = todayRain + precip.get(1).asDouble();
            double maxTemp = root.path("daily").path("temperature_2m_max").get(0).asDouble();
            return new WeatherForecast(todayRain, next48hRain, maxTemp, next48hRain >= 15.0);
        } catch (Exception e) {
            return new WeatherForecast(0.0, 0.0, 31.0, false);
        }
    }
    public record WeatherForecast(double todayRainMm, double next48hRainMm, double maxTempC, boolean rainAlert) {}
}
