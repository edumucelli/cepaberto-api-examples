<?php
declare(strict_types=1);
require __DIR__ . '/../api/v3/api.php';

function check(bool $condition, string $message): void {
    if (!$condition) throw new RuntimeException($message);
}
$socket = stream_socket_server('tcp://127.0.0.1:0');
$address = stream_socket_get_name($socket, false);
fclose($socket);
$log = tempnam(sys_get_temp_dir(), 'cep-php-');
$process = proc_open([PHP_BINARY, '-S', $address, __DIR__ . '/php_router.php'],
    [0 => ['pipe', 'r'], 1 => ['file', $log, 'a'], 2 => ['file', $log, 'a']], $pipes);
try {
    $ready = false;
    for ($attempt = 0; $attempt < 100; $attempt++) {
        $connection = @stream_socket_client('tcp://' . $address, $errno, $error, 0.1);
        if ($connection) { fclose($connection); $ready = true; break; }
        usleep(20000);
    }
    check($ready, 'O servidor local não iniciou');
    $api = new ServiceAPI('test-token', "http://$address/");
    $result = $api->getCep('01001000');
    check($result->cep === '01001000', 'Preserve zeros à esquerda');
    check(!isset($result->latitude), 'Coordenadas ausentes devem continuar ausentes');
    check($result->complemento === '- lado ímpar', 'Preserve complemento');
    check(json_encode($api->getCep('99999999')) === '{}', 'Preserve objeto vazio');
    check($api->getCities('AM') === [], 'Preserve lista vazia');
    $result = $api->getAddress('SP', 'São Paulo', 'Praça & Rua', 'Sé');
    check($result->received->cidade === 'São Paulo', 'Codifique acentos');
    check($result->received->logradouro === 'Praça & Rua', 'Codifique & como parte do valor');
    check($result->received->bairro === 'Sé', 'Envie bairro');
    check($api->getNearest('-23.5', '-46.6')->received->lng === '-46.6', 'Envie coordenadas');
    check($api->updateCeps(['01001000', '41400120']) === ['01001000'], 'Atualize usando POST de formulário');
    foreach ([400, 401, 403, 429] as $status) {
        try { $api->getCep((string)$status); throw new RuntimeException('Erro HTTP ignorado'); }
        catch (ApiException $error) {
            check($error->status === $status, 'Preserve status');
            check($error->retryAfter === '86400', 'Preserve Retry-After');
        }
    }
    try { $api->getCep('malformed'); throw new RuntimeException('JSON inválido ignorado'); }
    catch (JsonException $expected) {}
    try { $api->getAddress('SP', 'São Paulo', null, 'Sé'); throw new RuntimeException('bairro aceito sem logradouro'); }
    catch (InvalidArgumentException $expected) {}
    try { (new ServiceAPI('wrong-token', "http://$address/"))->getCep('01001000'); throw new RuntimeException('Token incorreto aceito'); }
    catch (ApiException $error) { check($error->status === 401, 'Autenticação deve falhar'); }
    echo "PHP: autenticação, cinco endpoints, codificação, resultados vazios e erros verificados\n";
} finally {
    proc_terminate($process);
    proc_close($process);
    unlink($log);
}
