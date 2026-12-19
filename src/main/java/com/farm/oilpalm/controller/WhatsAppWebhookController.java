package com.farm.oilpalm.controller;

import com.farm.oilpalm.service.FarmLedgerService;
import com.farm.oilpalm.service.TableImageService;
import com.farm.oilpalm.service.WhatsAppClient;
import com.farm.oilpalm.service.WhatsAppClient.ButtonOption;
import com.farm.oilpalm.service.WhatsAppMenuBuilder;
import com.fasterxml.jackson.databind.JsonNode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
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
    private static final long STALE_DAYS_THRESHOLD = 90L;

    private record DraftSession(
        String step,
        String pendingFertilizer,
        String selectedFertilizer,
        double ratePerUnit,
        double qty,
        String unit,
        LocalDate entryDate,
        boolean dateIsStale
    ) {}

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
                    clearSession(from);
                    handleSelection(from, interactive.path("list_reply").path("id").asText());
                } else if ("button_reply".equals(iType)) {
                    handleButtonReply(from, interactive.path("button_reply").path("id").asText());
                }
            } else if ("text".equals(type)) {
                handleText(from, msg.path("text").path("body").asText("").trim());
            }
        } catch (Exception e) {
            log.error("Error handling WhatsApp webhook", e);
        }
        return ResponseEntity.ok("EVENT_RECEIVED");
    }

    private void handleButtonReply(String from, String id) throws Exception {
        DraftSession s = loadSession(from);
        switch (id) {
            case "DRAFT_TYPO_YES" -> {
                if (s != null && s.pendingFertilizer() != null) {
                    DraftSession next = new DraftSession(
                        "AWAIT_QTY", null, s.pendingFertilizer(), s.ratePerUnit(), 0, "BAG", null, false
                    );
                    saveSession(from, next);
                    whatsAppClient.sendText(from,
                        "✅ Confirmed: *" + next.selectedFertilizer() + "*\n"
                        + "*Q2/4: How many bags or kg?* (e.g. `3` or `2.5 kg`)");
                }
            }
            case "DRAFT_TYPO_LIST" -> startFertilizerForm(from);
            case "DRAFT_SAVE" -> {
                if (s != null && s.selectedFertilizer() != null) {
                    persistFertilizerLog(from, s);
                }
            }
            case "DRAFT_EDIT_QTY" -> {
                if (s != null) {
                    saveSession(from, new DraftSession(
                        "AWAIT_QTY", null, s.selectedFertilizer(), s.ratePerUnit(), 0, s.unit(), s.entryDate(), s.dateIsStale()
                    ));
                    whatsAppClient.sendText(from, "*Q2/4: Enter updated quantity* (e.g. `3` or `2.5 kg`):");
                }
            }
            case "DRAFT_CANCEL" -> {
                clearSession(from);
                whatsAppClient.sendText(from, "Discarded. Send *Hi* anytime for Farm Menu.");
            }
            default -> handleSelection(from, id);
        }
    }

    private void handleText(String from, String text) {
        String lower = text.toLowerCase();
        if (lower.equals("cancel") || lower.equals("reset")) {
            clearSession(from);
            whatsAppClient.sendText(from, "Cancelled. Send *Hi* anytime for Farm Menu.");
            return;
        }

        DraftSession session = loadSession(from);
        if (session != null) {
            handleGuidedFertilizerStep(from, session, text);
            return;
        }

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
            handleFastFertilizerLog(from, text.substring(4).trim());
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
                Map<String, Double> rates = loadRates();
                double sspCost = 9 * rates.getOrDefault("Super (SSP)", 450.0);
                double boronCost = 15 * rates.getOrDefault("Boron (Boron)", 220.0);
                double mgCost = 2 * rates.getOrDefault("Magnesium (MgSO4)", 1200.0);
                double nextMopCost = 3 * rates.getOrDefault("Potash (MOP)", 1700.0);
                double nextUreaCost = 2.5 * rates.getOrDefault("Urea (Urea)", 266.5);
                double nextHumateCost = 3.5 * rates.getOrDefault("Potassium Humate (Humic)", 350.0);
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

            case "LOG_FERTILIZER" -> startFertilizerForm(from);

            case "LOG_IRRIGATION" -> whatsAppClient.sendText(from,
                "💧 *Log New Watering Entry*\n"
                + "Reply with hours and optional old date:\n"
                + "• `WATER 4`\n"
                + "• `WATER 4, 2026-12-16`");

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

    private void startFertilizerForm(String from) {
        saveSession(from, new DraftSession("AWAIT_FERTILIZER", null, null, 0, 0, "BAG", null, false));
        var cards = jdbcTemplate.queryForList(
            "SELECT display_name, society_rate_inr FROM fertilizer_rate_card ORDER BY id"
        );
        StringBuilder sb = new StringBuilder("🌱 *Q1/4: Which fertilizer did you apply?*\n\nSupported names:\n");
        for (var r : cards) {
            sb.append("• ").append(r.get("display_name"))
              .append(" (Rs. ").append(r.get("society_rate_inr")).append(")\n");
        }
        sb.append("\nReply with name or alias (e.g. `Potash`, `Super`, `పొటాష్`), or `CANCEL`.");
        whatsAppClient.sendText(from, sb.toString());
    }

    private void handleGuidedFertilizerStep(String from, DraftSession s, String text) {
        switch (s.step()) {
            case "AWAIT_FERTILIZER" -> {
                MatchResult match = matchFertilizer(text);
                if (match.exact()) {
                    saveSession(from, new DraftSession("AWAIT_QTY", null, match.displayName(), match.rate(), 0, "BAG", null, false));
                    whatsAppClient.sendText(from,
                        "✅ Selected: *" + match.displayName() + "* (Rs. " + Math.round(match.rate()) + "/unit)\n"
                        + "*Q2/4: How many bags or kg?* (e.g. `3` or `2.5 kg`)");
                } else if (match.displayName() != null) {
                    saveSession(from, new DraftSession("CONFIRM_FERTILIZER", match.displayName(), null, match.rate(), 0, "BAG", null, false));
                    whatsAppClient.sendInteractiveButtons(
                        from,
                        "🤔 Did you mean *" + match.displayName() + "* (Rs. " + Math.round(match.rate()) + "/unit)?",
                        List.of(
                            new ButtonOption("DRAFT_TYPO_YES", "Yes, " + shortTitle(match.displayName())),
                            new ButtonOption("DRAFT_TYPO_LIST", "Pick List"),
                            new ButtonOption("DRAFT_CANCEL", "Cancel")
                        )
                    );
                } else {
                    whatsAppClient.sendText(from,
                        "⚠️ Couldn't match `" + text + "`. Reply with a supported name (e.g., `Super (SSP)`, `Potash (MOP)`, `Urea (Urea)`, `DAP (DAP)`) or `CANCEL`.");
                }
            }

            case "CONFIRM_FERTILIZER" -> {
                String lower = text.toLowerCase();
                if (lower.equals("yes") || lower.equals("y") || text.contains("అవును")) {
                    saveSession(from, new DraftSession("AWAIT_QTY", null, s.pendingFertilizer(), s.ratePerUnit(), 0, "BAG", null, false));
                    whatsAppClient.sendText(from, "*Q2/4: How many bags or kg?* (e.g. `3` or `2.5 kg`)");
                } else {
                    startFertilizerForm(from);
                }
            }

            case "AWAIT_QTY" -> {
                try {
                    String unit = text.toLowerCase().contains("kg") ? "KG" : "BAG";
                    double qty = Double.parseDouble(text.replaceAll("[^0-9.]", ""));
                    if (qty <= 0) throw new NumberFormatException();
                    saveSession(from, new DraftSession("AWAIT_DATE", null, s.selectedFertilizer(), s.ratePerUnit(), qty, unit, null, false));
                    whatsAppClient.sendText(from,
                        "*Q3/4: On which date was it applied?*\n"
                        + "• Reply *TODAY* for " + LocalDate.now() + "\n"
                        + "• Or enter an *old/past date*: `YYYY-MM-DD` or `DD/MM/YYYY`\n"
                        + "⚠️ If skipped or stale (>90 days), we'll flag it for review.");
                } catch (NumberFormatException e) {
                    whatsAppClient.sendText(from, "⚠️ Please enter a valid number (e.g. `3` or `2.5 kg`).");
                }
            }

            case "AWAIT_DATE" -> {
                LocalDate today = LocalDate.now();
                LocalDate parsed = parseFlexibleDate(text);
                boolean stale = false;
                if (parsed == null) {
                    parsed = today;
                    stale = true;
                } else if (parsed.isAfter(today)) {
                    whatsAppClient.sendText(from, "⚠️ Date cannot be in the future. Enter *TODAY* or a past date.");
                    return;
                } else if (ChronoUnit.DAYS.between(parsed, today) > STALE_DAYS_THRESHOLD) {
                    stale = true;
                }

                DraftSession ready = new DraftSession(
                    "CONFIRM_SAVE", null, s.selectedFertilizer(), s.ratePerUnit(), s.qty(), s.unit(), parsed, stale
                );
                saveSession(from, ready);
                sendConfirmPrompt(from, ready);
            }

            case "CONFIRM_SAVE" -> {
                String lower = text.toLowerCase();
                if (lower.equals("save") || lower.equals("yes") || lower.equals("y")) {
                    persistFertilizerLog(from, s);
                } else {
                    clearSession(from);
                    whatsAppClient.sendText(from, "Discarded. Send *Hi* anytime for Farm Menu.");
                }
            }
        }
    }

    private void handleFastFertilizerLog(String from, String raw) {
        String[] parts = raw.split(",");
        if (parts.length < 2) {
            startFertilizerForm(from);
            return;
        }
        MatchResult match = matchFertilizer(parts[0].trim());
        if (match.displayName() == null) {
            startFertilizerForm(from);
            return;
        }
        double qty;
        try {
            qty = Double.parseDouble(parts[1].trim().replaceAll("[^0-9.]", ""));
        } catch (NumberFormatException e) {
            whatsAppClient.sendText(from, "⚠️ Invalid quantity in `LOG`. Example: `LOG Potash, 3`");
            return;
        }
        LocalDate today = LocalDate.now();
        LocalDate date = today;
        boolean stale = false;
        if (parts.length >= 3 && !parts[2].trim().isEmpty()) {
            LocalDate parsed = parseFlexibleDate(parts[2].trim());
            if (parsed == null || parsed.isAfter(today)) {
                stale = true;
            } else {
                date = parsed;
                stale = ChronoUnit.DAYS.between(date, today) > STALE_DAYS_THRESHOLD;
            }
        } else {
            stale = true; // No explicit date provided -> flag as default/stale for awareness
        }
        String unit = parts[1].toLowerCase().contains("kg") ? "KG" : "BAG";
        DraftSession ready = new DraftSession("CONFIRM_SAVE", null, match.displayName(), match.rate(), qty, unit, date, stale);
        saveSession(from, ready);
        sendConfirmPrompt(from, ready);
    }

    private void sendConfirmPrompt(String from, DraftSession s) {
        double estCost = s.qty() * s.ratePerUnit();
        String staleNote = s.dateIsStale()
            ? "\n⚠️ *Date Flag:* Missing or older than 90 days (check before saving)."
            : "";
        String body = "*Q4/4: Confirm Entry*\n"
            + "• Fertilizer: *" + s.selectedFertilizer() + "*\n"
            + "• Qty: " + s.qty() + " " + s.unit().toLowerCase() + "\n"
            + "• Date: " + s.entryDate() + "\n"
            + "• Est. Cost: *Rs. " + Math.round(estCost) + "*" + staleNote;

        whatsAppClient.sendInteractiveButtons(
            from,
            body,
            List.of(
                new ButtonOption("DRAFT_SAVE", "Save"),
                new ButtonOption("DRAFT_EDIT_QTY", "Edit Qty"),
                new ButtonOption("DRAFT_CANCEL", "Cancel")
            )
        );
    }

    private void persistFertilizerLog(String from, DraftSession s) {
        double estCost = s.qty() * s.ratePerUnit();
        jdbcTemplate.update(
            "INSERT INTO fertilizer_logs (farm_id, fertilizer_name, quantity, unit, applied_date, date_is_stale, estimated_cost, source) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, 'WHATSAPP_FORM')",
            DEFAULT_FARM_ID, s.selectedFertilizer(), s.qty(), s.unit(), Date.valueOf(s.entryDate()), s.dateIsStale(), estCost
        );
        clearSession(from);
        whatsAppClient.sendText(from,
            "✅ *Saved to Fertilizer Log!*\n"
            + s.selectedFertilizer() + " — " + s.qty() + " " + s.unit().toLowerCase()
            + " on " + s.entryDate() + " (Rs. " + Math.round(estCost) + ")"
            + (s.dateIsStale() ? "\n⚠️ Marked as stale/unverified date." : ""));
    }

    private DraftSession loadSession(String phone) {
        var rows = jdbcTemplate.queryForList(
            "SELECT step, pending_fertilizer, selected_fertilizer, rate_per_unit, qty, unit, entry_date, date_is_stale "
            + "FROM whatsapp_draft_sessions WHERE phone_number = ? AND expires_at > NOW()",
            phone
        );
        if (rows.isEmpty()) return null;
        var r = rows.get(0);
        Date d = (Date) r.get("entry_date");
        return new DraftSession(
            String.valueOf(r.get("step")),
            (String) r.get("pending_fertilizer"),
            (String) r.get("selected_fertilizer"),
            ((Number) r.get("rate_per_unit")).doubleValue(),
            ((Number) r.get("qty")).doubleValue(),
            r.get("unit") != null ? String.valueOf(r.get("unit")) : "BAG",
            d != null ? d.toLocalDate() : null,
            Boolean.TRUE.equals(r.get("date_is_stale"))
        );
    }

    private void saveSession(String phone, DraftSession s) {
        jdbcTemplate.update(
            "INSERT INTO whatsapp_draft_sessions "
            + "(phone_number, step, pending_fertilizer, selected_fertilizer, rate_per_unit, qty, unit, entry_date, date_is_stale, expires_at, updated_at) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NOW() + INTERVAL '24 hours', NOW()) "
            + "ON CONFLICT (phone_number) DO UPDATE SET "
            + "step = EXCLUDED.step, pending_fertilizer = EXCLUDED.pending_fertilizer, "
            + "selected_fertilizer = EXCLUDED.selected_fertilizer, rate_per_unit = EXCLUDED.rate_per_unit, "
            + "qty = EXCLUDED.qty, unit = EXCLUDED.unit, entry_date = EXCLUDED.entry_date, "
            + "date_is_stale = EXCLUDED.date_is_stale, expires_at = NOW() + INTERVAL '24 hours', updated_at = NOW()",
            phone, s.step(), s.pendingFertilizer(), s.selectedFertilizer(), s.ratePerUnit(),
            s.qty(), s.unit(), s.entryDate() != null ? Date.valueOf(s.entryDate()) : null, s.dateIsStale()
        );
    }

    private void clearSession(String phone) {
        jdbcTemplate.update("DELETE FROM whatsapp_draft_sessions WHERE phone_number = ?", phone);
    }

    private String shortTitle(String displayName) {
        String s = displayName.split("\\(")[0].trim();
        return s.length() > 14 ? s.substring(0, 14) : s;
    }

    private record MatchResult(boolean exact, String displayName, double rate) {}

    private MatchResult matchFertilizer(String input) {
        String clean = input.trim().toLowerCase();
        String alias = switch (clean) {
            case "పొటాష్", "potash", "mop", "potash (mop)" -> "Potash (MOP)";
            case "సూపర్", "super", "ssp", "super (ssp)" -> "Super (SSP)";
            case "యూరియా", "urea", "urea (urea)" -> "Urea (Urea)";
            case "మెగ్నీషియం", "magnesium", "mgso4", "magnesium (mgso4)" -> "Magnesium (MgSO4)";
            case "బోరాన్", "boron", "boron (boron)" -> "Boron (Boron)";
            case "dap", "dap (dap)" -> "DAP (DAP)";
            case "humate", "humic", "potassium humate", "potassium humate (humic)" -> "Potassium Humate (Humic)";
            case "zinc", "znso4", "zinc (znso4)" -> "Zinc (ZnSO4)";
            default -> null;
        };

        Map<String, Double> rates = loadRates();
        if (alias != null && rates.containsKey(alias)) {
            return new MatchResult(true, alias, rates.get(alias));
        }

        String bestName = null;
        double bestRate = 0.0;
        int bestDist = Integer.MAX_VALUE;
        for (var entry : rates.entrySet()) {
            String name = entry.getKey();
            String lowerName = name.toLowerCase();
            if (lowerName.contains(clean) || clean.contains(lowerName)) {
                return new MatchResult(true, name, entry.getValue());
            }
            String shortPart = lowerName.split("\\(")[0].trim();
            int dist = levenshtein(clean, shortPart);
            if (dist < bestDist) {
                bestDist = dist;
                bestName = name;
                bestRate = entry.getValue();
            }
        }
        if (bestName != null && bestDist <= 3) {
            return new MatchResult(false, bestName, bestRate);
        }
        return new MatchResult(false, null, 0.0);
    }

    private int levenshtein(String a, String b) {
        int[][] dp = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) dp[i][0] = i;
        for (int j = 0; j <= b.length(); j++) dp[0][j] = j;
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                dp[i][j] = Math.min(Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1), dp[i - 1][j - 1] + cost);
            }
        }
        return dp[a.length()][b.length()];
    }

    private LocalDate parseFlexibleDate(String raw) {
        String s = raw.trim().toLowerCase();
        if (s.equals("today") || s.equals("ఈరోజు")) return LocalDate.now();
        if (s.equals("yesterday") || s.equals("నిన్న")) return LocalDate.now().minusDays(1);
        List<DateTimeFormatter> fmts = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("d/M/yyyy"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("d-M-yyyy"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy")
        );
        for (DateTimeFormatter f : fmts) {
            try {
                return LocalDate.parse(raw.trim(), f);
            } catch (Exception ignored) { }
        }
        return null;
    }

    private Map<String, Double> loadRates() {
        Map<String, Double> rates = new LinkedHashMap<>();
        for (var row : jdbcTemplate.queryForList(
                "SELECT display_name, society_rate_inr FROM fertilizer_rate_card")) {
            Object rateObj = row.get("society_rate_inr");
            if (rateObj instanceof Number num) {
                rates.put(String.valueOf(row.get("display_name")), num.doubleValue());
            }
        }
        return rates;
    }

    private void handleManualWaterLog(String from, String raw) {
        LocalDate date = LocalDate.now();
        if (!raw.isEmpty() && raw.contains(",")) {
            String[] parts = raw.split(",");
            if (parts.length >= 2) {
                LocalDate parsed = parseFlexibleDate(parts[1]);
                if (parsed != null && !parsed.isAfter(LocalDate.now())) {
                    date = parsed;
                }
            }
        }
        LocalDate next = farmLedgerService.logIrrigation(DEFAULT_FARM_ID, date, "MANUAL", 0.0);
        whatsAppClient.sendText(from, "💧 *Watering Logged* for " + date + "\nNext recommended: *" + next + "*");
    }
}
