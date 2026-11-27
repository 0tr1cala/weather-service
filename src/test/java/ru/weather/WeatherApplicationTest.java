package ru.weather;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeatherApplicationTest {
    private static final String TEST_KEY = "local-test-key";
    private static final String FORECAST_JSON = "  " + """
            {
              "forecasts": [
                {"parts":{"night":{"temp_avg":40},"day":{"temp_min":-9,"temp_avg":-6}}},
                {"parts":{"day":{"temp_avg":1.5}}},
                {"parts":{"day":{"temp_avg":5}}},
                {"parts":{"day":{"temp_avg":100}}}
              ],
              "info": {"city":"Москва","temp":99},
              "fact": {"feels_like":-14,"temp":-9}
            }
            """;

    @Test
    void sendsGetWithCoordinatesLimitAndKeyThenPrintsOriginalJsonAndTemperatures() throws IOException {
        RunResult result = runAgainst(200, FORECAST_JSON, TEST_KEY, "-33.87", "151.21", "3");

        assertEquals(0, result.exitCode());
        assertEquals(new Request("GET", "/v2/forecast?lat=-33.87&lon=151.21&limit=3", TEST_KEY), result.request());
        String newline = System.lineSeparator();
        assertEquals(FORECAST_JSON + newline + "Текущая температура: -9 °C" + newline
                + "Средняя дневная температура за 3 сут.: 0.17 °C" + newline, result.output());
        assertEquals("", result.error());
    }

    @Test
    void defaultsToMoscowAndThreeDays() throws IOException {
        RunResult result = runAgainst(200, FORECAST_JSON, TEST_KEY);

        assertEquals(0, result.exitCode());
        assertEquals(new Request("GET", "/v2/forecast?lat=55.75&lon=37.62&limit=3", TEST_KEY), result.request());
    }

    @Test
    void usesOnlyFirstDayForOneDayForecast() throws IOException {
        RunResult result = runAgainst(200, FORECAST_JSON, TEST_KEY, "55.75", "37.62", "1");

        assertEquals(0, result.exitCode());
        assertTrue(result.output().contains("Средняя дневная температура за 1 сут.: -6.00 °C"));
    }

    @Test
    void reportsWhenApiReturnsFewerDaysThanRequested() throws IOException {
        RunResult result = runAgainst(200, FORECAST_JSON, TEST_KEY, "55.75", "37.62", "5");

        assertEquals(1, result.exitCode());
        assertTrue(result.output().contains("Текущая температура: -9 °C"));
        assertFalse(result.output().contains("Средняя дневная температура"));
        assertTrue(result.error().contains("Запрошено суток: 5, получено: 4."));
    }

    @Test
    void rejectsMissingDayTemperatureEvenWhenNightTemperatureIsPresent() throws IOException {
        String json = FORECAST_JSON.replace("\"temp_min\":-9,\"temp_avg\":-6", "\"temp_min\":-9");
        RunResult result = runAgainst(200, json, TEST_KEY, "55.75", "37.62", "1");

        assertEquals(1, result.exitCode());
        assertTrue(result.error().contains("forecasts[0].parts.day.temp_avg"));
        assertFalse(result.output().contains("Средняя дневная температура"));
    }

    @Test
    void requiresNumericFactTemperature() throws IOException {
        String json = FORECAST_JSON.replace("\"temp\":-9", "\"temp\":\"-9\"");
        RunResult result = runAgainst(200, json, TEST_KEY);

        assertEquals(1, result.exitCode());
        assertTrue(result.error().contains("fact.temp"));
    }

    @Test
    void printsErrorBodyAndExplainsForbiddenResponse() throws IOException {
        String json = "{\"status\":403,\"message\":\"Forbidden\"}";
        RunResult result = runAgainst(403, json, TEST_KEY);

        assertEquals(1, result.exitCode());
        assertEquals(json + System.lineSeparator(), result.output());
        assertTrue(result.error().contains("HTTP 403"));
        assertTrue(result.error().contains("REST v2 /forecast"));
        assertFalse(result.error().contains(TEST_KEY));
    }

    @Test
    void printsMalformedResponseBeforeReportingTheParsingError() throws IOException {
        String json = FORECAST_JSON + "[]";
        RunResult result = runAgainst(200, json, TEST_KEY);

        assertEquals(1, result.exitCode());
        assertEquals(json + System.lineSeparator(), result.output());
        assertTrue(result.error().contains("некорректный JSON"));
    }

    @Test
    void requiresKeyBeforeSendingRequest() throws IOException {
        RunResult result = runAgainst(200, FORECAST_JSON, "");

        assertEquals(2, result.exitCode());
        assertTrue(result.error().contains("YANDEX_WEATHER_API_KEY"));
        assertNull(result.request());
    }

    @Test
    void rejectsInvalidArgumentsBeforeSendingRequest() throws IOException {
        RunResult invalidLatitude = runAgainst(200, FORECAST_JSON, TEST_KEY, "91", "37.62", "3");
        RunResult invalidLongitude = runAgainst(200, FORECAST_JSON, TEST_KEY, "55.75", "NaN", "3");
        RunResult invalidLimit = runAgainst(200, FORECAST_JSON, TEST_KEY, "55.75", "37.62", "0");

        assertEquals(2, invalidLatitude.exitCode());
        assertEquals(2, invalidLongitude.exitCode());
        assertEquals(2, invalidLimit.exitCode());
        assertNull(invalidLatitude.request());
        assertNull(invalidLongitude.request());
        assertNull(invalidLimit.request());
    }

    private static RunResult runAgainst(int statusCode, String json, String key, String... args) throws IOException {
        AtomicReference<Request> request = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v2/forecast", exchange -> {
            try (exchange) {
                request.set(new Request(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                        exchange.getRequestHeaders().getFirst("X-Yandex-Weather-Key")));
                byte[] body = json.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                exchange.sendResponseHeaders(statusCode, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();

        try {
            URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v2/forecast");
            YandexWeatherClient client = new YandexWeatherClient(HttpClient.newHttpClient(), endpoint);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            ByteArrayOutputStream error = new ByteArrayOutputStream();
            try (PrintStream out = new PrintStream(output, true, StandardCharsets.UTF_8);
                 PrintStream err = new PrintStream(error, true, StandardCharsets.UTF_8)) {
                int exitCode = WeatherApplication.run(args, key, client, out, err);
                return new RunResult(exitCode, output.toString(StandardCharsets.UTF_8),
                        error.toString(StandardCharsets.UTF_8), request.get());
            }
        } finally {
            server.stop(0);
        }
    }

    private record Request(String method, String uri, String key) {
    }

    private record RunResult(int exitCode, String output, String error, Request request) {
    }
}
