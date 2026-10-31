<?php
declare(strict_types=1);

final class ApiException extends RuntimeException
{
    public function __construct(public int $status, public ?string $retryAfter, string $body)
    {
        parent::__construct("HTTP $status: " . substr($body, 0, 400)
            . ($retryAfter === null ? '' : " (Retry-After: $retryAfter segundos)"));
    }
}

final class ServiceAPI
{
    private string $token;
    private string $baseUrl;

    public function __construct(?string $token = null, string $baseUrl = 'https://www.cepaberto.com/api/v3/')
    {
        $this->token = $token ?? (getenv('CEPABERTO_TOKEN') ?: '');
        $this->baseUrl = $baseUrl;
        if ($this->token === '') {
            throw new InvalidArgumentException('Defina a variável de ambiente CEPABERTO_TOKEN');
        }
    }

    public function request(string $endpoint, array $params, bool $post = false): object|array
    {
        $query = http_build_query($params, '', '&', PHP_QUERY_RFC3986);
        $url = $this->baseUrl . $endpoint;
        $request = curl_init($post ? $url : "$url?$query");
        if ($request === false) {
            throw new RuntimeException('Não foi possível iniciar cURL');
        }
        $headers = [];
        try {
            curl_setopt_array($request, [
                CURLOPT_HTTPHEADER => ['Authorization: Token token=' . $this->token],
                CURLOPT_RETURNTRANSFER => true,
                CURLOPT_CONNECTTIMEOUT => 5,
                CURLOPT_TIMEOUT => 60,
                CURLOPT_HEADERFUNCTION => static function ($handle, string $line) use (&$headers): int {
                    $parts = explode(':', $line, 2);
                    if (count($parts) === 2) {
                        $headers[strtolower(trim($parts[0]))] = trim($parts[1]);
                    }
                    return strlen($line);
                },
            ]);
            if ($post) {
                curl_setopt($request, CURLOPT_POST, true);
                curl_setopt($request, CURLOPT_POSTFIELDS, $query);
            }
            $body = curl_exec($request);
            if ($body === false) {
                throw new RuntimeException('Falha de rede/cURL: ' . curl_error($request));
            }
            $status = curl_getinfo($request, CURLINFO_HTTP_CODE);
            if ($status < 200 || $status >= 300) {
                throw new ApiException($status, $headers['retry-after'] ?? null, $body);
            }
            // Preserve {} como objeto e [] como lista; CEPs continuam strings.
            $result = json_decode($body, false, 512, JSON_THROW_ON_ERROR);
            if (!is_object($result) && !is_array($result)) {
                throw new UnexpectedValueException('Resposta JSON inesperada');
            }
            return $result;
        } finally {
            // PHP 8 libera CurlHandle ao remover a última referência.
            unset($request);
        }
    }

    public function getCep(string $cep): object|array
    {
        return $this->request('cep', ['cep' => $cep]);
    }

    public function getNearest(string $lat, string $lng): object|array
    {
        return $this->request('nearest', ['lat' => $lat, 'lng' => $lng]);
    }

    public function getAddress(string $estado, string $cidade, ?string $logradouro = null, ?string $bairro = null): object|array
    {
        if ($bairro !== null && ($logradouro === null || trim($logradouro) === '')) {
            throw new InvalidArgumentException('bairro requer logradouro');
        }
        return $this->request('address', array_filter(compact('estado', 'cidade', 'logradouro', 'bairro'),
            static fn($value) => $value !== null));
    }

    public function getCities(string $estado): object|array
    {
        return $this->request('cities', ['estado' => $estado]);
    }

    public function updateCeps(array $ceps): object|array
    {
        return $this->request('update', ['ceps' => implode(',', $ceps)], true);
    }
}

if (realpath($_SERVER['SCRIPT_FILENAME'] ?? '') === __FILE__) {
    try {
        $operation = $argv[1] ?? '';
        $values = array_slice($argv, 2);
        $count = count($values);
        $valid = match ($operation) {
            'cep', 'cities', 'update' => $count === 1,
            'nearest' => $count === 2,
            'address' => $count >= 2 && $count <= 4,
            default => false,
        };
        if (!$valid) {
            throw new InvalidArgumentException('Uso: api.php cep CEP | nearest LAT LNG | address UF CIDADE [LOGRADOURO] [BAIRRO] | cities UF | update CEP,CEP');
        }
        $api = new ServiceAPI();
        $result = match ($operation) {
            'cep' => $api->getCep($values[0]),
            'nearest' => $api->getNearest(...$values),
            'address' => $api->getAddress(...$values),
            'cities' => $api->getCities($values[0]),
            'update' => $api->updateCeps(explode(',', $values[0])),
        };
        echo json_encode($result, JSON_UNESCAPED_UNICODE | JSON_PRETTY_PRINT | JSON_THROW_ON_ERROR), PHP_EOL;
    } catch (Throwable $error) {
        fwrite(STDERR, $error->getMessage() . PHP_EOL);
        exit(1);
    }
}
