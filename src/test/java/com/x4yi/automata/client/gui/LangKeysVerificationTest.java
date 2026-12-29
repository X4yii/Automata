package com.x4yi.automata.client.gui;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LangKeysVerificationTest {

    private static final Pattern TR_KEY_PATTERN = Pattern.compile("AutomataUiTheme\\.tr\\(\"([^\"]+)\"");

    @Test
    void enUsAndEsEsHaveIdenticalKeysAndCoverAllGuiTrCalls() throws IOException {
        Path langDir = Paths.get("src/main/resources/assets/automata/lang");
        Set<String> enKeys = readLangKeys(langDir.resolve("en_us.lang"));
        Set<String> esKeys = readLangKeys(langDir.resolve("es_es.lang"));

        Set<String> missingInEs = new HashSet<>(enKeys);
        missingInEs.removeAll(esKeys);
        Set<String> missingInEn = new HashSet<>(esKeys);
        missingInEn.removeAll(enKeys);
        assertEquals(new HashSet<>(), missingInEs, "Missing keys in es_es.lang");
        assertEquals(new HashSet<>(), missingInEn, "Missing keys in en_us.lang");

        Path guiDir = Paths.get("src/main/java/com/x4yi/automata/client/gui");
        try (Stream<Path> files = Files.walk(guiDir)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                String source = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                Matcher matcher = TR_KEY_PATTERN.matcher(source);
                while (matcher.find()) {
                    String key = matcher.group(1);
                    if (key.startsWith("entity.")) {
                        continue;
                    }
                    assertTrue(enKeys.contains(key), "Missing key in en_us.lang: " + key + " (used in " + file.getFileName() + ")");
                    assertTrue(esKeys.contains(key), "Missing key in es_es.lang: " + key + " (used in " + file.getFileName() + ")");
                }
            }
        }
    }

    private static Set<String> readLangKeys(Path path) throws IOException {
        Set<String> keys = new HashSet<>();
        for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int eq = trimmed.indexOf('=');
            if (eq > 0) {
                keys.add(trimmed.substring(0, eq).trim());
            }
        }
        return keys;
    }
}
