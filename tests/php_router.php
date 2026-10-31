<?php
if (($_SERVER['HTTP_AUTHORIZATION'] ?? '') !== 'Token token=test-token') {
    http_response_code(401);
    echo 'Unauthorized';
    return;
}
$params = $_SERVER['REQUEST_METHOD'] === 'POST' ? $_POST : $_GET;
$input = $params['cep'] ?? $params['ceps'] ?? '';
if (in_array($input, ['400', '401', '403', '429'], true)) {
    http_response_code((int)$input);
    header('Retry-After: 86400');
    echo $input === '400' ? '{"message":"invalid"}' : 'HTTP error in plain text';
    return;
}
if ($input === 'malformed') { echo '<html>bad gateway</html>'; return; }
header('Content-Type: application/json');
if ($input === '99999999') { echo '{}'; return; }
if (str_ends_with($_SERVER['REQUEST_URI'], '/unused')) { echo '[]'; return; }
$path = parse_url($_SERVER['REQUEST_URI'], PHP_URL_PATH);
if ($path === '/cities') { echo '[]'; return; }
if ($path === '/update') { echo '["01001000"]'; return; }
echo json_encode(['cep' => '01001000', 'complemento' => '- lado ímpar', 'received' => $params,
    'method' => $_SERVER['REQUEST_METHOD']], JSON_UNESCAPED_UNICODE);
