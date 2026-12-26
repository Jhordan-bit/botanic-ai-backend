package org.example;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.Executors;

public class Main {

    private static final int PORT = 8080;
    private static final int MAX_IMAGE_BYTES = 10 * 1024 * 1024; // 10 MB
    private static final List<String> GEMINI_MODELS = List.of(
            envOrDefault("GEMINI_MODEL", "gemini-3.5-flash"),
            "gemini-3.5-flash-lite"
    );

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    private static final String PLANT_PROMPT = """
            Analiza la imagen de esta planta y responde ÚNICAMENTE con un objeto JSON válido
            (sin markdown ni texto extra) con estas claves exactas:
            {
              "isPlant": true,
              "plantName": "nombre común",
              "scientificName": "nombre científico",
              "characteristics": "características visibles breves",
              "benefits": "beneficios o usos principales",
              "notes": "observaciones breves o advertencias"
            }
            Si no es una planta, pon "isPlant": false y explica en "notes".
            """;

    public static void main(String[] args) throws IOException {
        String apiKey = System.getenv("API");
        if (apiKey == null || apiKey.isBlank()) {
            System.err.println("ERROR: Configura la variable de entorno API antes de iniciar.");
            return;
        }

        PlantResponseProcessor processor = new PlantResponseProcessor();

        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
        server.createContext("/health", Main::handleHealth);
        server.createContext("/api/plant/analyze", exchange -> handlePlantAnalyze(exchange, apiKey, processor));
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();

        System.out.println("Botanic-AI Backend escuchando en http://localhost:" + PORT);
        System.out.println("Endpoint disponible: POST /api/plant/analyze");
        System.out.println("Modelos configurados (orden de intento): " + GEMINI_MODELS);
        System.out.println("Procesador de respuesta cargado: " + processor.getClass().getSimpleName());
    }

    private static void handleHealth(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Método no permitido\"}");
            return;
        }
        sendJson(exchange, 200, "{\"status\":\"ok\",\"service\":\"botanic-ai-backend\"}");
    }

    private static void handlePlantAnalyze(
            HttpExchange exchange,
            String apiKey,
            PlantResponseProcessor processor
    ) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Usa POST en /api/plant/analyze\"}");
            return;
        }

        Headers headers = exchange.getRequestHeaders();
        String contentType = headers.getFirst("Content-Type");
        if (contentType == null || contentType.isBlank()) {
            sendJson(exchange, 400, "{\"error\":\"Falta Content-Type\"}");
            return;
        }

        byte[] imageBytes;
        try (InputStream body = exchange.getRequestBody()) {
            imageBytes = body.readNBytes(MAX_IMAGE_BYTES + 1);
        }

        if (imageBytes.length == 0) {
            sendJson(exchange, 400, "{\"error\":\"No se recibió ninguna imagen\"}");
            return;
        }
        if (imageBytes.length > MAX_IMAGE_BYTES) {
            sendJson(exchange, 413, "{\"error\":\"La imagen supera el límite de 10 MB\"}");
            return;
        }

        try {
            String mimeType = normalizeMimeType(contentType);
            String rawGeminiResponse = analyzePlantWithGemini(apiKey, imageBytes, mimeType);

            PlantAnalysisResponse response = processor.processRawAiOutput(rawGeminiResponse);

            String jsonResponse = OBJECT_MAPPER.writeValueAsString(response);
            sendJson(exchange, 200, jsonResponse);
        } catch (GeminiUnavailableException ex) {
            ex.printStackTrace();
            sendJson(exchange, 503, "{\"error\":\"Gemini está temporalmente saturado, reintenta en unos segundos\"}");
        } catch (Exception ex) {
            ex.printStackTrace();
            sendJson(exchange, 500, "{\"error\":\"Error al analizar la planta\"}");
        }
    }

    private static String analyzePlantWithGemini(
            String apiKey,
            byte[] imageBytes,
            String mimeType
    ) throws IOException, InterruptedException {
        String base64Image = Base64.getEncoder().encodeToString(imageBytes);

        ObjectNode payload = OBJECT_MAPPER.createObjectNode();
        ArrayNode contents = payload.putArray("contents");
        ObjectNode contentItem = contents.addObject();
        ArrayNode parts = contentItem.putArray("parts");

        ObjectNode textPart = parts.addObject();
        textPart.put("text", PLANT_PROMPT);

        ObjectNode inlineDataPart = parts.addObject();
        ObjectNode inlineData = inlineDataPart.putObject("inline_data");
        inlineData.put("mime_type", mimeType);
        inlineData.put("data", base64Image);

        ObjectNode generationConfig = payload.putObject("generationConfig");
        generationConfig.put("responseMimeType", "application/json");

        String requestBody = OBJECT_MAPPER.writeValueAsString(payload);

        int maxAttemptsPerModel = 2;
        IOException lastError = null;
        boolean sawTransientError = false;

        for (String model : GEMINI_MODELS) {
            String endpoint = "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent";
            long backoffMs = 1000L;

            for (int attempt = 1; attempt <= maxAttemptsPerModel; attempt++) {
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(endpoint))
                        .header("Content-Type", "application/json; charset=UTF-8")
                        .header("x-goog-api-key", apiKey)
                        .timeout(Duration.ofSeconds(45))
                        .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                        .build();

                HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();

                if (status == 503 || status == 429) {
                    sawTransientError = true;
                    lastError = new IOException("Error de Gemini API (HTTP " + status + ") en " + model + ": " + response.body());
                    if (attempt < maxAttemptsPerModel) {
                        Thread.sleep(backoffMs);
                        backoffMs *= 2;
                        continue;
                    }
                    break; // pasar al siguiente modelo de respaldo
                }

                if (status < 200 || status >= 300) {
                    throw new IOException("Error de Gemini API (HTTP " + status + ") en " + model + ": " + response.body());
                }

                JsonNode root = OBJECT_MAPPER.readTree(response.body());
                JsonNode textNode = root.path("candidates")
                        .path(0)
                        .path("content")
                        .path("parts")
                        .path(0)
                        .path("text");

                if (textNode.isMissingNode() || textNode.asText().isBlank()) {
                    throw new IOException("Gemini no devolvió texto en candidates[0].content.parts[0].text");
                }

                return textNode.asText();
            }
        }

        if (sawTransientError) {
            throw new GeminiUnavailableException(lastError != null ? lastError.getMessage() : "Gemini 503/429", lastError);
        }
        throw lastError != null ? lastError : new IOException("No se pudo obtener respuesta de Gemini");
    }

    private static String envOrDefault(String key, String fallback) {
        String value = System.getenv(key);
        return (value == null || value.isBlank()) ? fallback : value.trim();
    }

    private static String normalizeMimeType(String contentType) {
        int semicolonIdx = contentType.indexOf(';');
        String baseType = (semicolonIdx >= 0 ? contentType.substring(0, semicolonIdx) : contentType)
                .trim()
                .toLowerCase();
        if (!baseType.startsWith("image/")) {
            return "image/jpeg";
        }
        return baseType;
    }

    private static void sendJson(HttpExchange exchange, int statusCode, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        Headers responseHeaders = exchange.getResponseHeaders();
        responseHeaders.set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static final class GeminiUnavailableException extends IOException {
        GeminiUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}