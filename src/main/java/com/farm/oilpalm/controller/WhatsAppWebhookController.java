package com.farm.oilpalm.controller;

import com.farm.oilpalm.service.FarmLedgerService;
import com.farm.oilpalm.service.TableImageService;
import com.farm.oilpalm.service.WhatsAppClient;
import com.farm.oilpalm.service.WhatsAppMenuBuilder;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/webhook/whatsapp")
public class WhatsAppWebhookController {
    private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookController.class);
    private static final Long DEFAULT_FARM_ID = 1L;

    @Value("${whatsapp.verify-token:oilpalm_secret_token}")
    private String verifyToken;

    private final WhatsAppClient whatsAppClient;
    private final WhatsAppMenuBuilder menuBuilder;
    private final TableImageService tableImageService;
    private final FarmLedgerService farmLedgerService;
    private final JdbcTemplate jdbcTemplate;

    public WhatsAppWebhookController(
            WhatsAppClient whatsAppClient,
            WhatsAppMenuBuilder menuBuilder,
            TableImageService tableImageService,
            FarmLedgerService farmLedgerService,
            JdbcTemplate jdbcTemplate) {
        this.whatsAppClient = whatsAppClient;
        this.menuBuilder = menuBuilder;
        this.tableImageService = tableImageService;
        this.farmLedgerService = farmLedgerService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping
    public ResponseEntity<String> verifyWebhook(
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String token,
            @RequestParam(name = "hub.challenge", required = false) String challenge) {
        if ("subscribe".equals(mode) && verifyToken.equals(token)) {
            return ResponseEntity.ok(challenge);
        }
        return ResponseEntity.status(403).body("Forbidden");
    }

    @PostMapping
    public ResponseEntity<String> receiveMessage(@RequestBody JsonNode payload) {
        try {
            JsonNode messages = payload.path("entry").path(0).path("changes").path(0).path("value").path("messages");
            if (!messages.isArray() || messages.isEmpty()) {
                return ResponseEntity.ok("EVENT_RECEIVED");
            }
            JsonNode msg = messages.get(0);
            String from = msg.path("from").asText();
            String type = msg.path("type").asText();

            if ("interactive".equals(type)) {
                JsonNode interactive = msg.path("interactive");
                String iType = interactive.path("type").asText();
                if ("list_reply".equals(iType)) {
                    handleSelection(from, interactive.path("list_reply").path("id").asText());
                } else if ("button_reply".equals(iType)) {
                    handleSelection(from, interactive.path("button_reply").path("id").asText());
                }
            } else if ("text".equals(type)) {
                handleText(from, msg.path("text").path("body").asText("").trim());
            }
        } catch (Exception e) {
            log.error("Error handling WhatsApp webhook", e);
        }
        return ResponseEntity.ok("EVENT_RECEIVED");
    }

    private void handleText(String from, String text) {
        String lower = text.toLowerCase();
        if (lower.equals("hi") || lower.equals("hello") || lower.equals("menu")
                || lower.equals("status") || text.contains("నమస్కారం")) {
            whatsAppClient.sendRawPayload(menuBuilder.buildMainMenuList(from));
            return;
        }
        if (text.contains("తోట లెక్క")) {
            whatsAppClient.sendText(from, farmLedgerService.buildFarmSummary(DEFAULT_FARM_ID));
            return;
        }
        if (lower.startsWith("log ")) {
            handleManualFertilizerLog(from, text.substring(4).trim());
            return;
        }
        if (lower.startsWith("water")) {
            handleManualWaterLog(from, text.replaceFirst("(?i)^water\\s*", "").trim());
            return;
        }
        whatsAppClient.sendRawPayload(menuBuilder.buildMainMenuList(from));
    }

    private void handleSelection(String from, String id) throws Exception {
        switch (id) {
            case "VIEW_CHART" -> whatsAppClient.sendText(from, farmLedgerService.buildFarmSummary(DEFAULT_FARM_ID));

            case "MENU_FERTILIZER" -> {
                LocalDate lastMgSo4 = LocalDate.of(2026, 12, 16);
                LocalDate nextDue = lastMgSo4.plusDays(20);
                long daysLeft = ChronoUnit.DAYS.between(LocalDate.now(), nextDue);
                String card = "🌱 *Fertilizer Status*\n"
                    + "• *Last Applied:* 16 Dec 2026 — Magnesium (MgSO4) (2 bags = 476g/plant)\n"
                    + "• *Next Due:* 05 Jan 2027 — 3 bags Potash (MOP) + 2.5 bags Urea (Urea) + 3.5 kg Potassium Humate\n"
                    + "• *Status:* " + (daysLeft > 0 ? "Upcoming in " + daysLeft + " days" : "Due now!");
                whatsAppClient.sendRawPayload(
                    menuBuilder.buildStatusCardWithButtons(from, card, "DONE_FERTILIZER", "LOG_FERTILIZER", "TABLE_EXPENSE"));
            }

            case "MENU_IRRIGATION" -> {
                String card = "💧 *Watering Schedule*\n"
                    + "• *Soil:* Black Soil (Basin/Flood)\n"
                    + "• *Farm:* 2.65 acres (210 trees), Ampapuram\n"
                    + "• *Tip:* Morning cycle recommended";
                whatsAppClient.sendRawPayload(
                    menuBuilder.buildStatusCardWithButtons(from, card, "DONE_IRRIGATION", "LOG_IRRIGATION", "VIEW_CHART"));
            }

            case "MENU_SPRAY" -> {
                byte[] png = tableImageService.renderTablePng(
                    "Spray & Insecticide Log (210 Trees)",
                    List.of("Date", "Chemical / Dose", "Target Pest"),
                    List.of(List.of("No entries yet", "Log first spray", "-")),
                    new int[]{140, 250, 180}
                );
                whatsAppClient.uploadAndSendPng(from, png, "spray_log.png", "🐛 Spray & Insecticide Log");
            }

            case "MENU_EXPENSE", "TABLE_EXPENSE" -> {
                Map<String, Double> rates = new LinkedHashMap<>();
                for (var row : jdbcTemplate.queryForList(
                        "SELECT display_name, society_rate_inr FROM fertilizer_rate_card")) {
                    Object rateObj = row.get("society_rate_inr");
                    if (rateObj instanceof Number num) {
                        rates.put(String.valueOf(row.get("display_name")), num.doubleValue());
                    }
                }

                double sspRate = rates.getOrDefault("Super (SSP)", 450.0);
                double boronRate = rates.getOrDefault("Boron (Boron)", 220.0);
                double mgRate = rates.getOrDefault("Magnesium (MgSO4)", 1200.0);
                double mopRate = rates.getOrDefault("Potash (MOP)", 1700.0);
                double ureaRate = rates.getOrDefault("Urea (Urea)", 266.5);
                double humateRate = rates.getOrDefault("Potassium Humate (Humic)", 350.0);

                double sspCost = 9 * sspRate;
                double boronCost = 15 * boronRate;
                double mgCost = 2 * mgRate;
                double nextMopCost = 3 * mopRate;
                double nextUreaCost = 2.5 * ureaRate;
                double nextHumateCost = 3.5 * humateRate;
                double totalCost = sspCost + boronCost + mgCost + nextMopCost + nextUreaCost + nextHumateCost;

                List<List<String>> rows = new ArrayList<>();
                rows.add(List.of("Complete", "Super (SSP)", "9 bags", String.format("Rs. %.0f", sspCost)));
                rows.add(List.of("Complete", "Boron (Boron)", "15 kg", String.format("Rs. %.0f", boronCost)));
                rows.add(List.of("16 Dec 2026", "Magnesium (MgSO4)", "2 bags", String.format("Rs. %.0f", mgCost)));
                rows.add(List.of("05 Jan 2027", "Potash (MOP)", "3 bags", String.format("Rs. %.0f", nextMopCost)));
                rows.add(List.of("05 Jan 2027", "Urea (Urea)", "2.5 bags", String.format("Rs. %.0f", nextUreaCost)));
                rows.add(List.of("05 Jan 2027", "Potassium Humate", "3.5 kg", String.format("Rs. %.0f", nextHumateCost)));
                rows.add(List.of("TOTAL", "All Splits", "-", String.format("Rs. %.0f", totalCost)));

                byte[] png = tableImageService.renderTablePng(
                    "Fertilizer Expense Ledger (210 Trees)",
                    List.of("Date", "Fertilizer", "Qty", "Cost (Rs.)"),
                    rows,
                    new int[]{130, 210, 110, 120}
                );
                whatsAppClient.uploadAndSendPng(from, png, "expense_ledger.png", "💰 Fertilizer Expense Ledger (Rate Card Calc)");
            }

            case "MENU_HARVEST" -> {
                byte[] png = tableImageService.renderTablePng(
                    "Harvest & Revenue Summary",
                    List.of("Date", "Weight (T)", "Rate/T", "Revenue (Rs.)"),
                    List.of(List.of("Patanjali (2km)", "-", "-", "Ready to log")),
                    new int[]{160, 130, 120, 150}
                );
                whatsAppClient.uploadAndSendPng(from, png, "harvest_revenue.png", "🌴 Harvest & Revenue Summary");
            }

            case "LOG_FERTILIZER" -> {
                var cards = jdbcTemplate.queryForList(
                    "SELECT display_name, bag_weight_kg, society_rate_inr FROM fertilizer_rate_card ORDER BY id"
                );
                StringBuilder sb = new StringBuilder("➕ *Log Fertilizer (Date defaults to today)*\n");
                sb.append("Next due tip: `LOG Potash (MOP), 3`\n\n*Rate Card:*\n");
                for (var r : cards) {
                    sb.append("• ").append(r.get("display_name"))
                      .append(" — Rs. ").append(r.get("society_rate_inr"))
                      .append(" (").append(r.get("bag_weight_kg")).append("kg)\n");
                }
                sb.append("\nReply: `LOG <Name>, <Qty>` (aliases like `Super`, `Urea`, `పొటాష్` work).");
                whatsAppClient.sendText(from, sb.toString());
            }

            case "LOG_IRRIGATION" -> whatsAppClient.sendText(from,
                "💧 *Log New Watering Entry*\n"
                + "Reply with hours (and optional date):\n"
                + "• `WATER 4`\n"
                + "• `WATER 4, 2026-12-20`");

            case "DONE_IRRIGATION" -> {
                LocalDate next = farmLedgerService.logIrrigation(DEFAULT_FARM_ID, LocalDate.now(), "MANUAL", 0.0);
                whatsAppClient.sendText(from, "✅ Irrigation logged for today. Next recommended: " + next);
            }

            case "DONE_FERTILIZER" -> {
                String reply = farmLedgerService.handleQuickButton(DEFAULT_FARM_ID, id);
                whatsAppClient.sendText(from, reply != null && !reply.isBlank() ? reply : "✅ Fertilizer marked done today!");
            }

            default -> whatsAppClient.sendRawPayload(menuBuilder.buildMainMenuList(from));
        }
    }

    private void handleManualFertilizerLog(String from, String raw) {
        String[] parts = raw.split(",");
        if (parts.length < 2) {
            whatsAppClient.sendText(from, "⚠️ Format: `LOG Super (SSP), 2` (name, qty, optional YYYY-MM-DD)");
            return;
        }
        String nameInput = parts[0].trim();
        double qty;
        try {
            qty = Double.parseDouble(parts[1].trim());
        } catch (NumberFormatException e) {
            whatsAppClient.sendText(from, "⚠️ Quantity must be a number. Example: `LOG Urea, 2.5`");
            return;
        }
        LocalDate date = LocalDate.now();
        if (parts.length >= 3 && !parts[2].trim().isEmpty()) {
            try {
                date = LocalDate.parse(parts[2].trim());
            } catch (Exception ignored) { }
        }

        String normalized = switch (nameInput.toLowerCase()) {
            case "పొటాష్", "potash", "mop" -> "Potash (MOP)";
            case "సూపర్", "super", "ssp" -> "Super (SSP)";
            case "యూరియా", "urea" -> "Urea (Urea)";
            case "మెగ్నీషియం", "magnesium", "mgso4", "magnesuim" -> "Magnesium (MgSO4)";
            case "బోరాన్", "boron" -> "Boron (Boron)";
            case "dap" -> "DAP (DAP)";
            case "humate", "humic" -> "Potassium Humate (Humic)";
            default -> nameInput;
        };

        var rows = jdbcTemplate.queryForList(
            "SELECT display_name, society_rate_inr FROM fertilizer_rate_card "
            + "WHERE LOWER(display_name) LIKE LOWER(?) OR LOWER(common_name) LIKE LOWER(?) OR LOWER(short_code) LIKE LOWER(?) "
            + "LIMIT 1",
            "%" + normalized + "%", "%" + normalized + "%", "%" + normalized + "%"
        );

        String matchedName = nameInput;
        double rate = 0.0;
        if (!rows.isEmpty()) {
            matchedName = String.valueOf(rows.get(0).get("display_name"));
            rate = ((Number) rows.get(0).get("society_rate_inr")).doubleValue();
        }
        double cost = qty * rate;

        whatsAppClient.sendText(from,
            "✅ *Entry Received*\n"
            + "• Fertilizer: *" + matchedName + "*\n"
            + "• Qty: " + qty + "\n"
            + "• Date: " + date + "\n"
            + (rate > 0 ? "• Rate Card Cost: *Rs. " + Math.round(cost) + "* (Rs. " + Math.round(rate) + "/unit)"
                        : "• Note: Not found in rate card (cost Rs. 0)"));
    }

    private void handleManualWaterLog(String from, String raw) {
        LocalDate date = LocalDate.now();
        if (!raw.isEmpty() && raw.contains(",")) {
            String[] parts = raw.split(",");
            if (parts.length >= 2) {
                try {
                    date = LocalDate.parse(parts[1].trim());
                } catch (Exception ignored) { }
            }
        }
        LocalDate next = farmLedgerService.logIrrigation(DEFAULT_FARM_ID, date, "MANUAL", 0.0);
        whatsAppClient.sendText(from, "💧 *Watering Logged* for " + date + "\nNext recommended: *" + next + "*");
    }
}
