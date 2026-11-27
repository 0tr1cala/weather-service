package ru.weather;

import com.fasterxml.jackson.core.JsonProcessingException;

import java.io.IOException;
import java.io.PrintStream;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;

public final class WeatherApplication {
    private static final String API_KEY_VARIABLE = "YANDEX_WEATHER_API_KEY";
    private static final String USAGE = """
            Запуск: java -jar target/weather-service.jar [lat lon limit]
            lat и lon — широта и долгота в градусах. Дробную часть вводите через точку.
            limit — число суток, включая сегодня.
            Без аргументов: Москва (55.75, 37.62), 3 суток.
            """;

    private WeatherApplication() {
    }

    public static void main(String[] args) {
        int exitCode = run(args, System.getenv(API_KEY_VARIABLE), new YandexWeatherClient(), System.out, System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args, String apiKey, YandexWeatherClient client, PrintStream out, PrintStream err) {
        if (args.length == 1 && "--help".equals(args[0])) {
            out.print(USAGE);
            return 0;
        }

        Options options;
        try {
            options = Options.parse(args);
        } catch (IllegalArgumentException exception) {
            err.println("Ошибка: " + exception.getMessage());
            err.print(USAGE);
            return 2;
        }

        if (apiKey == null || apiKey.isBlank()) {
            err.println("Ошибка: задайте переменную окружения " + API_KEY_VARIABLE + ".");
            return 2;
        }
        String key = apiKey.strip();
        if (!key.matches("[!-~]+")) {
            err.println("Ошибка: проверьте формат ключа в " + API_KEY_VARIABLE + ".");
            return 2;
        }

        HttpResponse<String> response;
        try {
            response = client.fetch(options.latitude(), options.longitude(), options.limit(), key);
        } catch (HttpTimeoutException exception) {
            err.println("Ошибка: истекло время ожидания ответа от Яндекс Погоды.");
            return 1;
        } catch (IOException exception) {
            err.println("Ошибка: не удалось подключиться к API Яндекс Погоды.");
            return 1;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            err.println("Запрос к API прерван.");
            return 1;
        }

        out.println(response.body());
        int statusCode = response.statusCode();
        if (statusCode < 200 || statusCode >= 300) {
            err.println("Ошибка: Яндекс Погода вернула HTTP " + statusCode + ".");
            if (statusCode == 401 || statusCode == 403) {
                err.println("Проверьте ключ, срок его действия и наличие доступа к REST v2 /forecast.");
            } else if (statusCode == 429) {
                err.println("Проверьте ограничения на число запросов в вашем тарифе.");
            }
            return 1;
        }

        try {
            WeatherForecast forecast = WeatherForecast.parse(response.body());
            out.println("Текущая температура: " + forecast.currentTemperature().toPlainString() + " °C");
            out.println("Средняя дневная температура за " + options.limit() + " сут.: "
                    + forecast.averageDayTemperature(options.limit()).toPlainString() + " °C");
            return 0;
        } catch (JsonProcessingException exception) {
            err.println("Ошибка: API вернул некорректный JSON.");
        } catch (IllegalArgumentException exception) {
            err.println("Ошибка: " + exception.getMessage());
        }
        return 1;
    }

    private record Options(double latitude, double longitude, int limit) {
        private static Options parse(String[] args) {
            if (args.length == 0) {
                return new Options(55.75, 37.62, 3);
            }
            if (args.length != 3) {
                throw new IllegalArgumentException("Укажите все три аргумента: lat lon limit.");
            }

            double latitude = coordinate(args[0], 90, "lat");
            double longitude = coordinate(args[1], 180, "lon");
            int limit;
            try {
                limit = Integer.parseInt(args[2]);
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException("limit должен быть положительным целым числом.");
            }
            if (limit < 1) {
                throw new IllegalArgumentException("limit должен быть положительным целым числом.");
            }
            return new Options(latitude, longitude, limit);
        }

        private static double coordinate(String value, int bound, String name) {
            double coordinate;
            try {
                coordinate = Double.parseDouble(value);
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException(name + " должен быть числом. Используйте точку.");
            }
            if (!Double.isFinite(coordinate) || Math.abs(coordinate) > bound) {
                throw new IllegalArgumentException(name + " должен быть в диапазоне от " + -bound + " до " + bound + ".");
            }
            return coordinate;
        }
    }
}
