package com.farm.oilpalm.onboarding;

public record InboundMessage(
    String messageId,
    String from,
    String text,
    String buttonReplyId,
    String language
) {
    public String languageOrDefault(String fallback) {
        return (language == null || language.isBlank()) ? fallback : language;
    }
}
