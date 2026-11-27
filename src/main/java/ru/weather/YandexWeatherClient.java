package ru.weather;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

final class YandexWeatherClient {
    private static final URI FORECAST_ENDPOINT = URI.create("https://api.weather.yandex.ru/v2/forecast");

    private final HttpClient httpClient;
    private final URI endpoint;

    YandexWeatherClient() {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(), FORECAST_ENDPOINT);
    }

    YandexWeatherClient(HttpClient httpClient, URI endpoint) {
        this.httpClient = httpClient;
        this.endpoint = endpoint;
    }

    HttpResponse<String> fetch(double latitude, double longitude, int limit, String apiKey)
            throws IOException, InterruptedException {
        URI uri = URI.create(endpoint + "?lat=" + BigDecimal.valueOf(latitude).toPlainString()
                + "&lon=" + BigDecimal.valueOf(longitude).toPlainString() + "&limit=" + limit);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json")
                .header("X-Yandex-Weather-Key", apiKey)
                .GET()
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}
