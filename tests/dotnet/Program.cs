using CepAberto;
using System.Net;
using System.Text.Json;

var assertions = 0;
void Check(bool condition, string message)
{
    assertions++;
    if (!condition) throw new Exception(message);
}
using var handler = new StubHandler();
using var client = new HttpClient(handler) { Timeout = TimeSpan.FromSeconds(60) };
var api = new Api(client, "test-token");
var cep = await api.SearchByCepAsync("01001000");
Check(cep?.Number == "01001000", "Leading zero");
Check(cep!.Latitude is null && cep.Longitude is null && cep.Altitude is null, "Missing coordinates remain null");
Check(cep.Complement == "lado ímpar", "Complemento");
Check(handler.Auth == "Token token=test-token", "Authentication");
Check(handler.Uri!.AbsolutePath == "/api/v3/cep" && handler.Uri.Query == "?cep=01001000", "CEP endpoint");
handler.Body = "{}";
Check(await api.SearchByCepAsync("99999999") is null, "Empty object is not found");
handler.Body = "{\"cep\":\"01001000\",\"latitude\":\"-23.5\",\"longitude\":\"-46.6\"}";
Check((await api.SearchNearestAsync("-23.5", "-46.6"))?.Latitude == "-23.5", "Coordinate strings");
Check(handler.Uri!.AbsolutePath == "/api/v3/nearest", "Nearest endpoint");
await api.SearchByAddressAsync("SP", "São Paulo", "Praça & Rua", "Sé");
Check(handler.Uri!.AbsolutePath == "/api/v3/address", "Address endpoint");
Check(handler.Uri.Query.Contains("%26"), "Escape ampersand");
Check(Uri.UnescapeDataString(handler.Uri.Query).Contains("cidade=São Paulo&logradouro=Praça & Rua"), "UTF-8 parameters");
await api.SearchByAddressAsync("SP", "São Paulo");
Check(!handler.Uri.Query.Contains("logradouro"), "Omit optional street");
var before = handler.Calls;
try { await api.SearchByAddressAsync("SP", "São Paulo", bairro: "Sé"); throw new Exception("Invalid address accepted"); }
catch (ArgumentException) { Check(handler.Calls == before, "Invalid address sends no request"); }
handler.Body = "[]";
Check((await api.SearchCitiesAsync("AM")).GetArrayLength() == 0, "Cities list");
Check(handler.Uri!.AbsolutePath == "/api/v3/cities", "Cities endpoint");
handler.Body = "[\"01001000\"]";
Check((await api.UpdateCepsAsync("01001000,41400120"))[0].GetString() == "01001000", "Update strings");
Check(handler.Method == HttpMethod.Post && handler.Form == "ceps=01001000%2C41400120", "POST form");
foreach (var status in new[] { 400, 401, 403, 429 })
{
    handler.Status = (HttpStatusCode)status;
    handler.Body = "HTTP error in plain text";
    before = handler.Calls;
    try { await api.SearchByCepAsync("01001000"); throw new Exception("HTTP error ignored"); }
    catch (ApiException error)
    {
        Check(error.Status == status && error.RetryAfter == "86400", "Preserve status and Retry-After");
        Check(handler.Calls == before + 1, "No automatic retries");
    }
}
handler.Status = HttpStatusCode.OK;
handler.Body = "<html>bad gateway</html>";
try { await api.SearchByCepAsync("01001000"); throw new Exception("Malformed JSON accepted"); }
catch (JsonException) { Check(true, "Malformed JSON fails"); }
handler.Fail = true;
try { await api.UpdateCepsAsync("01001000"); throw new Exception("Network timeout ignored"); }
catch (TaskCanceledException) { Check(true, "Timeout preserved"); }
Console.WriteLine($"C#: {assertions} assertions passed");

sealed class StubHandler : HttpMessageHandler
{
    public string Body = "{\"cep\":\"01001000\",\"complemento\":\"lado ímpar\"}";
    public HttpStatusCode Status = HttpStatusCode.OK;
    public bool Fail;
    public int Calls;
    public string? Auth;
    public Uri? Uri;
    public HttpMethod? Method;
    public string? Form;

    protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken token)
    {
        Calls++;
        if (Fail) throw new TaskCanceledException("timeout");
        Auth = string.Join(",", request.Headers.GetValues("Authorization"));
        Uri = request.RequestUri;
        Method = request.Method;
        Form = request.Content is null ? null : await request.Content.ReadAsStringAsync(token);
        var response = new HttpResponseMessage(Status) { Content = new StringContent(Body) };
        response.Headers.Add("Retry-After", "86400");
        return response;
    }
}
