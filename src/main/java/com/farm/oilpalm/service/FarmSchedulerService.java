package com.farm.oilpalm.service;
import com.farm.oilpalm.model.FarmProfile;
import com.farm.oilpalm.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service @RequiredArgsConstructor
public class FarmSchedulerService {
    private final FarmProfileRepository farmRepo;
    private final FertilizerLogRepository fertRepo;
    private final IrrigationLogRepository irrRepo;
    private final FarmLedgerService ledgerService;
    private final WeatherService weatherService;
    private final WhatsAppClient whatsAppClient;

    @Scheduled(cron = "0 0 7 * * *", zone = "Asia/Kolkata")
    public void sendDailyFarmAlert() {
        FarmProfile f = farmRepo.findById(1L).orElseThrow();
        WeatherService.WeatherForecast w = weatherService.getForecast(f.getLatitude(), f.getLongitude());
        LocalDate today = LocalDate.now();
        if (w.todayRainMm() >= 20.0) {
            ledgerService.logIrrigation(f.getId(), today, "RAINFALL", w.todayRainMm());
            whatsAppClient.sendText(f.getPhoneNumber(), ":rain_cloud: వర్షం పడింది కాబట్టి నీటి తడి 10 రోజులు వాయిదా వేశాను.");
            return;
        }
        LocalDate lastMg = fertRepo.findLastAppliedDate(f.getId(), "MAGNESIUM");
        long days = lastMg != null ? ChronoUnit.DAYS.between(lastMg, today) : 30;
        double mop = fertRepo.sumKgSince(f.getId(), "MOP", LocalDate.of(2026, 12, 1));
        LocalDate nextW = irrRepo.findLatestNextDueDate(f.getId());
        StringBuilder msg = new StringBuilder(String.format(":palm_tree: *ఆయిల్ పామ్ మిత్ర*\n:thermometer: ఎండ: %.0f°C | వర్షం: %.1f mm\n\n", w.maxTempC(), w.next48hRainMm()));
        boolean act = false;
        if (days >= 20 && mop < 100.0) {
            act = true;
            msg.append(w.rainAlert() ? ":warning: వర్ష సూచన ఉంది, ఎరువు వాయిదా వేయండి.\n" : ":white_check_mark: *3 MOP + 2.5 యూరియా + 3.5 kg పొటాషియం హ్యూమేట్* వేసి నీరు పెట్టండి.\n");
        }
        if (nextW != null && !today.isBefore(nextW) && !w.rainAlert()) {
            act = true;
            msg.append(":droplet: నల్ల నేల పగుళ్లు రాకుండా నీరు కట్టండి.\n");
        }
        if (act) {
            whatsAppClient.sendInteractiveButtons(f.getPhoneNumber(), msg.toString(), List.of(
                new WhatsAppClient.ButtonOption("LOG_PLANNED_FERT", "ఎరువు వేశాను"),
                new WhatsAppClient.ButtonOption("LOG_WATER", "నీరు పెట్టాను"),
                new WhatsAppClient.ButtonOption("VIEW_CHART", "తోట లెక్క")));
        }
    }
}
