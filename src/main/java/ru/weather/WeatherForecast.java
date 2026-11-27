package ru.weather;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;

final class WeatherForecast {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private final JsonNode root;

    private WeatherForecast(JsonNode root) {
        this.root = root;
    }

    static WeatherForecast parse(String response) throws JsonProcessingException {
        JsonNode root = OBJECT_MAPPER.readTree(response);
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("Ожидался объект JSON с данными о погоде.");
        }
        return new WeatherForecast(root);
    }

    BigDecimal currentTemperature() {
        return temperature(root.path("fact").path("temp"), "fact.temp");
    }

    BigDecimal averageDayTemperature(int limit) {
        JsonNode forecasts = root.path("forecasts");
        if (!forecasts.isArray()) {
            throw new IllegalArgumentException("В ответе отсутствует массив forecasts.");
        }
        if (forecasts.size() < limit) {
            throw new IllegalArgumentException(
                    "Запрошено суток: " + limit + ", получено: " + forecasts.size() + ".");
        }

        BigDecimal sum = BigDecimal.ZERO;
        for (int index = 0; index < limit; index++) {
            JsonNode average = forecasts.get(index).path("parts").path("day").path("temp_avg");
            sum = sum.add(temperature(average, "forecasts[" + index + "].parts.day.temp_avg"));
        }
        return sum.divide(BigDecimal.valueOf(limit), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal temperature(JsonNode node, String field) {
        if (!node.isNumber()) {
            throw new IllegalArgumentException("Отсутствует числовое значение " + field + ".");
        }
        return node.decimalValue();
    }
}
