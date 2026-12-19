package com.farm.oilpalm.controller;
import com.farm.oilpalm.model.FarmProfile;
import com.farm.oilpalm.repository.FarmProfileRepository;
import com.farm.oilpalm.service.FarmLedgerService;
import com.farm.oilpalm.service.FarmSchedulerService;
import com.farm.oilpalm.service.WeatherService;
import com.farm.oilpalm.service.WhatsAppClient;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController @RequestMapping("/api/test") @RequiredArgsConstructor
public class FarmTestController {
    private final FarmProfileRepository farmRepo;
    private final FarmSchedulerService schedulerService;
    private final FarmLedgerService ledgerService;
    private final WeatherService weatherService;
    private final WhatsAppClient whatsAppClient;

    @PostMapping("/trigger-morning-alert")
    public ResponseEntity<Map<String, String>> triggerMorningAlert() {
        schedulerService.sendDailyFarmAlert();
        return ResponseEntity.ok(Map.of("status", "SENT"));
    }

    @PostMapping("/force-sample-alert")
    public ResponseEntity<Map<String, Object>> forceSampleAlert(@RequestParam(required = false) String phone) {
        FarmProfile f = farmRepo.findById(1L).orElseThrow();
        String target = (phone != null && !phone.isBlank()) ? phone : f.getPhoneNumber();
        WeatherService.WeatherForecast w = weatherService.getForecast(f.getLatitude(), f.getLongitude());
        String msg = String.format(":palm_tree: *ఆయిల్ పామ్ మిత్ర - టెస్ట్ అలర్ట్*\n:thermometer: ఎండ: %.0f°C | వర్షం: %.1f mm\n\n:white_check_mark: *3 MOP + 2.5 యూరియా + 3.5 kg పొటాషియం హ్యూమేట్* వేసి నీరు పెట్టండి.", w.maxTempC(), w.next48hRainMm());
        whatsAppClient.sendInteractiveButtons(target, msg, List.of(
            new WhatsAppClient.ButtonOption("LOG_PLANNED_FERT", "ఎరువు వేశాను"),
            new WhatsAppClient.ButtonOption("LOG_WATER", "నీరు పెట్టాను"),
            new WhatsAppClient.ButtonOption("VIEW_CHART", "తోట లెక్క")));
        return ResponseEntity.ok(Map.of("status", "SENT", "sentTo", target));
    }

    @GetMapping("/summary")
    public ResponseEntity<String> getSummary() {
        return ResponseEntity.ok(ledgerService.buildFarmSummary(1L));
    }
}
