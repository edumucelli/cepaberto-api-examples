package cepaberto;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Uma operação por execução. Aguarde pelo menos 1 segundo entre requisições. */
public final class Api {
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();
    private final Gson gson = new Gson();
    private final String token;
    private final URI baseUri;

    public Api(String token) {
        this(token, URI.create("https://www.cepaberto.com/api/v3/"));
    }

    Api(String token, URI baseUri) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Defina a variável de ambiente CEPABERTO_TOKEN");
        }
        this.token = token;
        this.baseUri = baseUri;
    }

    public Optional<Cep> searchByCep(String cep) throws IOException, InterruptedException {
        return cepFrom(request("cep", Map.of("cep", cep), false));
    }

    public Optional<Cep> searchNearest(String lat, String lng) throws IOException, InterruptedException {
        return cepFrom(request("nearest", Map.of("lat", lat, "lng", lng), false));
    }

    public Optional<Cep> searchByAddress(String estado, String cidade, String logradouro, String bairro)
            throws IOException, InterruptedException {
        if (bairro != null && (logradouro == null || logradouro.isBlank())) {
            throw new IllegalArgumentException("bairro requer logradouro");
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("estado", estado);
        params.put("cidade", cidade);
        if (logradouro != null) params.put("logradouro", logradouro);
        if (bairro != null) params.put("bairro", bairro);
        return cepFrom(request("address", params, false));
    }

    public JsonElement searchCities(String estado) throws IOException, InterruptedException {
        return request("cities", Map.of("estado", estado), false);
    }

    public JsonElement updateCeps(String ceps) throws IOException, InterruptedException {
        return request("update", Map.of("ceps", ceps), true);
    }

    private JsonElement request(String endpoint, Map<String, String> params, boolean post)
            throws IOException, InterruptedException {
        StringBuilder query = new StringBuilder();
        params.forEach((key, value) -> {
            if (query.length() > 0) query.append('&');
            query.append(URLEncoder.encode(key, StandardCharsets.UTF_8)).append('=')
                    .append(URLEncoder.encode(value, StandardCharsets.UTF_8));
        });
        URI uri = baseUri.resolve(endpoint + (post ? "" : "?" + query));
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(60))
                .header("Authorization", "Token token=" + token);
        if (post) {
            builder.header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(query.toString()));
        }
        HttpResponse<String> response = client.send(builder.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new ApiException(response.statusCode(),
                    response.headers().firstValue("Retry-After").orElse(null), response.body());
        }
        try {
            JsonElement json = JsonParser.parseString(response.body());
            if (!json.isJsonObject() && !json.isJsonArray()) throw new IOException("Resposta JSON inesperada");
            return json;
        } catch (JsonParseException error) {
            throw new IOException("Resposta JSON inválida", error);
        }
    }

    private Optional<Cep> cepFrom(JsonElement json) throws IOException {
        if (!json.isJsonObject()) throw new IOException("Resposta de CEP inesperada");
        if (json.getAsJsonObject().size() == 0) return Optional.empty();
        Cep cep = gson.fromJson(json, Cep.class);
        if (cep.cep == null) throw new IOException("Resposta sem o campo cep");
        return Optional.of(cep);
    }

    public static final class ApiException extends IOException {
        public final int status;
        public final String retryAfter;

        ApiException(int status, String retryAfter, String body) {
            super("HTTP " + status + ": " + body.substring(0, Math.min(body.length(), 400))
                    + (retryAfter == null ? "" : " (Retry-After: " + retryAfter + " segundos)"));
            this.status = status;
            this.retryAfter = retryAfter;
        }
    }

    public static final class Cep {
        public String cep;
        public Double altitude;
        public Double latitude;
        public Double longitude;
        public String bairro;
        public String logradouro;
        public String complemento;
        public Cidade cidade;
        public Estado estado;
    }

    public static final class Cidade {
        public String nome;
        public Integer ddd;
        public String ibge;
    }

    public static final class Estado {
        public String sigla;
    }

    public static void main(String[] args) {
        try {
            if (args.length == 0) throw new IllegalArgumentException("Informe uma operação; veja README.md");
            String operation = args[0];
            int count = args.length - 1;
            boolean valid = (operation.equals("cep") || operation.equals("cities") || operation.equals("update"))
                    ? count == 1 : operation.equals("nearest") ? count == 2
                    : operation.equals("address") && count >= 2 && count <= 4;
            if (!valid) throw new IllegalArgumentException("Argumentos inválidos; veja README.md");
            Api api = new Api(System.getenv("CEPABERTO_TOKEN"));
            Object result;
            switch (operation) {
                case "cep": result = api.searchByCep(args[1]).orElse(null); break;
                case "nearest": result = api.searchNearest(args[1], args[2]).orElse(null); break;
                case "address": result = api.searchByAddress(args[1], args[2],
                        count >= 3 ? args[3] : null, count >= 4 ? args[4] : null).orElse(null); break;
                case "cities": result = api.searchCities(args[1]); break;
                default: result = api.updateCeps(args[1]);
            }
            System.out.println(result == null ? "{}" : api.gson.toJson(result));
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            System.err.println("Requisição interrompida");
            System.exit(1);
        } catch (IOException | IllegalArgumentException | JsonParseException error) {
            System.err.println(error.getMessage());
            System.exit(1);
        }
    }
}
