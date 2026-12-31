package com.farm.oilpalm.service;

import jakarta.annotation.PostConstruct;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

@Service
public class MessageService {

    private final Map<String, Properties> bundles = new ConcurrentHashMap<>();

    @PostConstruct
    void load() {
        bundles.put("en", loadBundle("messages_en.properties"));
        bundles.put("te", loadBundle("messages_te.properties"));
    }

    private Properties loadBundle(String path) {
        Properties props = new Properties();
        try (var in = new ClassPathResource(path).getInputStream();
             var reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            props.load(reader);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to load " + path, e);
        }
        return props;
    }

    public String get(String lang, String key, Object... args) {
        String normalized = "te".equalsIgnoreCase(lang) ? "te" : "en";
        Properties props = bundles.getOrDefault(normalized, bundles.get("en"));
        String pattern = props.getProperty(key);
        if (pattern == null && !"en".equals(normalized)) {
            pattern = bundles.get("en").getProperty(key, key);
        }
        if (pattern == null) {
            return key;
        }
        return args.length == 0 ? pattern : MessageFormat.format(pattern, args);
    }
}
