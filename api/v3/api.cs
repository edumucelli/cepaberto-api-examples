using System.Net;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace CepAberto;

public sealed class ApiException(int status, string? retryAfter, string body)
    : HttpRequestException($"HTTP {status}: {body[..Math.Min(body.Length, 400)]}"
        + (retryAfter is null ? "" : $" (Retry-After: {retryAfter} segundos)"))
{
    public int Status { get; } = status;
    public string? RetryAfter { get; } = retryAfter;
}

public sealed class Api(HttpClient client, string token, Uri? baseUri = null)
{
    private readonly Uri baseUri = baseUri ?? new("https://www.cepaberto.com/api/v3/");

    private async Task<JsonElement> RequestAsync(string endpoint, Dictionary<string, string> parameters, bool post = false)
    {
        if (string.IsNullOrWhiteSpace(token))
            throw new ArgumentException("Defina a variável de ambiente CEPABERTO_TOKEN");
        var query = string.Join("&", parameters.Select(pair =>
            $"{Uri.EscapeDataString(pair.Key)}={Uri.EscapeDataString(pair.Value)}"));
        using var request = new HttpRequestMessage(post ? HttpMethod.Post : HttpMethod.Get,
            new Uri(baseUri, endpoint + (post ? "" : "?" + query)));
        request.Headers.Add("Authorization", $"Token token={token}");
        if (post) request.Content = new FormUrlEncodedContent(parameters);
        using var response = await client.SendAsync(request);
        var body = await response.Content.ReadAsStringAsync();
        if (!response.IsSuccessStatusCode)
        {
            var retry = response.Headers.TryGetValues("Retry-After", out var values) ? values.FirstOrDefault() : null;
            throw new ApiException((int)response.StatusCode, retry, body);
        }
        using var document = JsonDocument.Parse(body);
        if (document.RootElement.ValueKind is not (JsonValueKind.Object or JsonValueKind.Array))
            throw new JsonException("Resposta JSON inesperada");
        return document.RootElement.Clone();
    }

    private static Cep? ReadCep(JsonElement json)
    {
        if (json.ValueKind != JsonValueKind.Object) throw new JsonException("Resposta de CEP inesperada");
        if (!json.EnumerateObject().Any()) return null;
        var cep = json.Deserialize<Cep>();
        if (cep?.Number is null) throw new JsonException("Resposta sem o campo cep");
        return cep;
    }

    public async Task<Cep?> SearchByCepAsync(string cep) =>
        ReadCep(await RequestAsync("cep", new() { ["cep"] = cep }));

    public async Task<Cep?> SearchNearestAsync(string lat, string lng) =>
        ReadCep(await RequestAsync("nearest", new() { ["lat"] = lat, ["lng"] = lng }));

    public async Task<Cep?> SearchByAddressAsync(string estado, string cidade, string? logradouro = null, string? bairro = null)
    {
        if (bairro is not null && string.IsNullOrWhiteSpace(logradouro))
            throw new ArgumentException("bairro requer logradouro");
        Dictionary<string, string> parameters = new() { ["estado"] = estado, ["cidade"] = cidade };
        if (logradouro is not null) parameters["logradouro"] = logradouro;
        if (bairro is not null) parameters["bairro"] = bairro;
        return ReadCep(await RequestAsync("address", parameters));
    }

    public Task<JsonElement> SearchCitiesAsync(string estado) =>
        RequestAsync("cities", new() { ["estado"] = estado });

    public Task<JsonElement> UpdateCepsAsync(string ceps) =>
        RequestAsync("update", new() { ["ceps"] = ceps }, post: true);
}

public sealed class Cep
{
    [JsonPropertyName("cep")] public string? Number { get; set; }
    [JsonPropertyName("logradouro")] public string? Street { get; set; }
    [JsonPropertyName("bairro")] public string? District { get; set; }
    [JsonPropertyName("complemento")] public string? Complement { get; set; }
    [JsonPropertyName("latitude")] public string? Latitude { get; set; }
    [JsonPropertyName("longitude")] public string? Longitude { get; set; }
    [JsonPropertyName("altitude")] public double? Altitude { get; set; }
    [JsonPropertyName("cidade")] public City? City { get; set; }
    [JsonPropertyName("estado")] public State? State { get; set; }
}

public sealed class City
{
    [JsonPropertyName("nome")] public string? Name { get; set; }
    [JsonPropertyName("ibge")] public string? Ibge { get; set; }
    [JsonPropertyName("ddd")] public int? Ddd { get; set; }
}

public sealed class State
{
    [JsonPropertyName("sigla")] public string? Code { get; set; }
}

public static class Program
{
    public static async Task<int> Main(string[] args)
    {
        try
        {
            if (args.Length == 0) throw new ArgumentException("Informe uma operação; veja README.md");
            var count = args.Length - 1;
            var valid = args[0] switch
            {
                "cep" or "cities" or "update" => count == 1,
                "nearest" => count == 2,
                "address" => count is >= 2 and <= 4,
                _ => false,
            };
            if (!valid) throw new ArgumentException("Argumentos inválidos; veja README.md");
            // Reutilize HttpClient em aplicações que fazem várias consultas.
            using var client = new HttpClient { Timeout = TimeSpan.FromSeconds(60) };
            var api = new Api(client, Environment.GetEnvironmentVariable("CEPABERTO_TOKEN") ?? "");
            object? result = args[0] switch
            {
                "cep" => await api.SearchByCepAsync(args[1]),
                "nearest" => await api.SearchNearestAsync(args[1], args[2]),
                "address" => await api.SearchByAddressAsync(args[1], args[2],
                    count >= 3 ? args[3] : null, count >= 4 ? args[4] : null),
                "cities" => await api.SearchCitiesAsync(args[1]),
                _ => await api.UpdateCepsAsync(args[1]),
            };
            Console.WriteLine(result is null ? "{}" : JsonSerializer.Serialize(result,
                new JsonSerializerOptions { WriteIndented = true, DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull }));
            return 0;
        }
        catch (Exception error) when (error is HttpRequestException or TaskCanceledException or JsonException or ArgumentException)
        {
            Console.Error.WriteLine(error.Message);
            return 1;
        }
    }
}
