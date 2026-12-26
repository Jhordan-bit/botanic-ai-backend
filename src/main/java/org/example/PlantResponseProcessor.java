package org.example;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public class PlantResponseProcessor {

    private final ObjectMapper objectMapper = new ObjectMapper();

    public PlantAnalysisResponse processRawAiOutput(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return new PlantAnalysisResponse(
                    "No identificada",
                    "Desconocido",
                    "No se recibió información suficiente de la imagen.",
                    "No disponible",
                    false,
                    "Respuesta vacía de la IA"
            );
        }

        String cleanedJson = stripMarkdownCodeFences(rawText.trim());

        try {
            JsonNode root = objectMapper.readTree(cleanedJson);

            boolean isPlant = root.path("isPlant").asBoolean(true);
            String plantName = root.path("plantName").asText("Planta no identificada").trim();
            String scientificName = root.path("scientificName").asText("Nombre científico no disponible").trim();
            String characteristics = root.path("characteristics").asText("Sin características detalladas.").trim();
            String benefits = root.path("benefits").asText("Sin beneficios registrados.").trim();
            String notes = root.path("notes").asText("").trim();

            return new PlantAnalysisResponse(
                    plantName,
                    scientificName,
                    characteristics,
                    benefits,
                    isPlant,
                    notes
            );
        } catch (Exception e) {
            // Respaldo por si el modelo responde en texto plano en vez de JSON estricto
            return new PlantAnalysisResponse(
                    "Consulta procesada",
                    "Revisar detalle",
                    cleanedJson,
                    "Consulta la descripción generada por la IA.",
                    true,
                    "Salida convertida desde texto plano"
            );
        }
    }

    private String stripMarkdownCodeFences(String text) {
        String result = text;
        if (result.startsWith("```json")) {
            result = result.substring("```json".length()).trim();
        } else if (result.startsWith("```")) {
            result = result.substring("```".length()).trim();
        }
        if (result.endsWith("```")) {
            result = result.substring(0, result.length() - 3).trim();
        }
        return result;
    }
}