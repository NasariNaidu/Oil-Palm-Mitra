package com.farm.oilpalm.service;
import com.farm.oilpalm.model.*;
import com.farm.oilpalm.repository.*;
import com.fasterxml.jackson.databind.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.regex.*;

@Service @RequiredArgsConstructor
public class FarmLedgerService {
    private final FarmProfileRepository farmRepo;
    private final FertilizerLogRepository fertRepo;
    private final IrrigationLogRepository irrRepo;
    private final ObjectMapper mapper = new ObjectMapper();

    public String buildFarmSummary(Long farmId) {
        FarmProfile f = farmRepo.findById(farmId).orElseThrow();
        LocalDate s = LocalDate.of(2026, 7, 1);
        double u = fertRepo.sumKgSince(farmId, "UREA", s), m = fertRepo.sumKgSince(farmId, "MOP", s);
        double ssp = fertRepo.sumKgSince(farmId, "SSP", s), mg = fertRepo.sumKgSince(farmId, "MAGNESIUM", s);
        double b = fertRepo.sumKgSince(farmId, "BORON", s), h = fertRepo.sumKgSince(farmId, "POTASSIUM_HUMATE", s);
        return String.format("210 చెట్ల లెక్క:\n• యూరియా: %.1f kg\n• పొటాష్: %.1f kg\n• హ్యూమేట్: %.2f kg\n• సూపర్: %.1f kg\n• మెగ్నీషియం: %.1f kg (%s)\n• బోరాన్: %.1f kg\n• తదుపరి నీటి తడి: %s",
            u, m, h, ssp, mg, fertRepo.findLastAppliedDate(farmId, "MAGNESIUM"), b, irrRepo.findLatestNextDueDate(farmId));
    }

    @Transactional
    public String handleQuickButton(Long farmId, String id) {
        FarmProfile f = farmRepo.findById(farmId).orElseThrow();
        LocalDate t = LocalDate.now();
        return switch (id) {
            case "LOG_PLANNED_FERT" -> {
                saveFert(f, t, "MOP", 3.0, 150.0, 5250.0, "Jan");
                saveFert(f, t, "UREA", 2.5, 112.5, 825.0, "Jan");
                saveFert(f, t, "POTASSIUM_HUMATE", 0.0, 3.5, 280.0, "15g/plant");
                logIrrigation(farmId, t, "CANAL_BORE", 0.0);
                yield ":white_check_mark: నమోదు పూర్తయింది! 3 MOP + 2.5 యూరియా + 3.5 kg హ్యూమేట్ మరియు నీటి తడి నమోదయ్యాయి.";
            }
            case "LOG_WATER" -> ":droplet: నీటి తడి నమోదైంది. తదుపరి అలర్ట్: " + logIrrigation(farmId, t, "CANAL_BORE", 0.0);
            case "VIEW_CHART" -> ":bar_chart: " + buildFarmSummary(farmId);
            default -> "మీ సందేశం అందింది.";
        };
    }

    @Transactional
    public String parseAiActionAndSave(Long farmId, String ai) {
        Matcher m = Pattern.compile("```json\\s*(\\{.*?\\})\\s*```", Pattern.DOTALL).matcher(ai);
        if (m.find()) {
            try {
                JsonNode j = mapper.readTree(m.group(1));
                FarmProfile f = farmRepo.findById(farmId).orElseThrow();
                LocalDate t = LocalDate.now();
                if ("FERTILIZER".equals(j.path("action").asText())) {
                    for (JsonNode i : j.path("fertilizers")) {
                        double bags = i.path("bags").asDouble(0);
                        saveFert(f, t, i.path("type").asText().toUpperCase(), bags, i.path("kg").asDouble(bags * 50), 0.0, "Voice/Text");
                    }
                }
                if (j.path("irrigated").asBoolean(false) || "IRRIGATION".equals(j.path("action").asText())) logIrrigation(farmId, t, "CANAL_BORE", 0.0);
            } catch (Exception ignored) {}
            return ai.replaceAll("```json\\s*\\{.*?\\}\\s*```", "").trim();
        }
        return ai;
    }

    public LocalDate logIrrigation(Long farmId, LocalDate d, String src, double rain) {
        Month m = d.getMonth();
        LocalDate next = d.plusDays((m == Month.MARCH || m == Month.APRIL || m == Month.MAY) ? 7 : 11);
        IrrigationLog l = new IrrigationLog();
        l.setFarmId(farmId); l.setIrrigatedDate(d); l.setSource(src); l.setRainfallMm(rain); l.setNextDueDate(next);
        irrRepo.save(l);
        return next;
    }

    private void saveFert(FarmProfile f, LocalDate d, String type, double bags, double kg, double cost, String note) {
        FertilizerLog l = new FertilizerLog();
        l.setFarmId(f.getId()); l.setAppliedDate(d); l.setFertilizerType(type); l.setBagsCount(bags);
        l.setTotalKg(kg); l.setPerPlantGrams((kg * 1000.0) / f.getPalmCount()); l.setCostInr(cost); l.setNotes(note);
        fertRepo.save(l);
    }
}
