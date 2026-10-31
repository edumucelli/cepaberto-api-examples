# Exemplos de uso da API do CEP Aberto

Clientes executáveis da API V3 em Bash (cURL), Python, C#, Java e PHP.
Consulte a [documentação pública](https://www.cepaberto.com/api-de-cep) e obtenha
seu token em [Token da API](https://www.cepaberto.com/api_key), após criar uma conta
gratuita e confirmar seu e-mail.

## Token e primeira consulta

Defina seu token no ambiente do processo. Não o publique em código, repositórios,
URLs, aplicações de navegador ou relatos de erro. O cabeçalho enviado é
`Authorization: Token token=SEU_TOKEN`, incluindo o prefixo `Token token=`.

```sh
export CEPABERTO_TOKEN='SEU_TOKEN'
bash api/v3/api.sh cep 01001000
```

Execute **uma operação por vez** e aguarde pelo menos **1 segundo entre
requisições**, inclusive entre programas e endpoints diferentes. Os exemplos
não executam sequências de consultas nem repetem chamadas automaticamente.
Em aplicações com vários usuários ou processos, coordene esse intervalo no
servidor: os limites de consulta são compartilhados por IP de saída.

## Instalação e execução

Execute os comandos a partir da raiz deste repositório. Os exemplos abaixo
fazem uma consulta de CEP; substitua os argumentos conforme a tabela seguinte.

| Linguagem | Dependências | Arquivo | cep | nearest | address | cities | update |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Bash | Bash e cURL ≥ 7.76 | [api.sh](api/v3/api.sh) | ✓ | ✓ | ✓ | ✓ | ✓ |
| Python | Python ≥ 3.9 e Requests | [api.py](api/v3/api.py) | ✓ | ✓ | ✓ | ✓ | ✓ |
| C# | SDK .NET 10, sem pacotes externos | [api.cs](api/v3/api.cs) | ✓ | ✓ | ✓ | ✓ | ✓ |
| Java | JDK ≥ 11, Maven e Gson | [Api.java](api/v3/Api.java) | ✓ | ✓ | ✓ | ✓ | ✓ |
| PHP | PHP ≥ 8.2 com extensão cURL | [api.php](api/v3/api.php) | ✓ | ✓ | ✓ | ✓ | ✓ |

### Bash

```sh
bash api/v3/api.sh cep 01001000
```

O corpo da resposta vai para stdout; status e cabeçalhos (incluindo `Retry-After`)
vão para stderr. Respostas HTTP de erro produzem status de saída diferente de zero.

### Python

```sh
python3 -m venv .venv
. .venv/bin/activate
python -m pip install -r requirements.txt
python api/v3/api.py cep 01001000
```

Para reutilizar o cliente, instancie `CepAberto` e seus métodos. O resultado é
um dicionário ou lista; teste se o dicionário está vazio antes de acessar campos.
Erros HTTP lançam `requests.HTTPError`, com status, corpo e cabeçalhos disponíveis
em `error.response`; erros de rede e timeout lançam `requests.RequestException`.

### C#

```sh
dotnet run --project api/v3/CepAberto.csproj -- cep 01001000
```

O cliente usa `HttpClient` e `System.Text.Json`. Reutilize o `HttpClient` em sua
aplicação e configure seu `Timeout`. Consultas sem resultado retornam `null` nos
métodos de CEP; campos opcionais também são anuláveis. `ApiException` preserva
`Status` e `RetryAfter`. O programa imprime `{}` para consultas sem resultado.

### Java

O [pom.xml](api/v3/pom.xml) instala Gson; não são necessários Lombok ou OkHttp.

```sh
mvn -q -f api/v3/pom.xml compile exec:java -Dexec.args='cep 01001000'
```

Consultas sem resultado retornam `Optional.empty()`. Falhas HTTP lançam
`ApiException`, com `status` e `retryAfter`; falhas de rede continuam sendo
`IOException`. Coordenadas e altitude usam `Double` anulável, para distinguir
ausência de zero. A saída do cliente Java converte coordenadas decimais em números;
na resposta HTTP original, latitude e longitude são strings.

### PHP

Confira a extensão com `php --ri curl`. Não há dependências Composer.

```sh
php api/v3/api.php cep 01001000
```

O cliente usa `http_build_query` para codificar parâmetros em UTF-8. Retorna
objetos e listas, preservando a diferença entre `{}` e `[]`. Falhas de rede/cURL
lançam `RuntimeException`; erros HTTP lançam `ApiException`, com `status` e
`retryAfter`. As exceções não são transformadas em respostas de sucesso.

## Operações e parâmetros

Use os mesmos argumentos em qualquer linguagem; mantenha valores com espaços
entre aspas. Em Java, passe todos os argumentos em `-Dexec.args` e coloque aspas
duplas ao redor dos nomes, por exemplo
`-Dexec.args='address SP "São Paulo" "Praça da Sé"'`.

| Argumentos | Requisição | Observações |
| --- | --- | --- |
| `cep 01001000` | `GET /cep` | String com 8 dígitos, sem hífen; preserve zeros à esquerda |
| `nearest -23.5479099981 -46.636` | `GET /nearest` | Latitude de -90 a 90, longitude de -180 a 180; ponto decimal; raio de 10 km |
| `address SP "São Paulo" "Praça da Sé" "Sé"` | `GET /address` | UF e cidade obrigatórias; logradouro e bairro opcionais; bairro requer logradouro |
| `cities AM` | `GET /cities` | Nomes de localidades para usar em `cidade`, incluindo distritos |
| `update 01001000,41400120` | `POST /update` | Campo de formulário `ceps`, até 5 CEPs de 8 dígitos separados por vírgula |

`/address` retorna **um único CEP**, mesmo se a rua tiver vários. Não aceita
número do imóvel nem lista todos os resultados. Sem logradouro, procura apenas
o CEP geral da localidade; a ausência desse registro pode resultar em `{}`.
Estado ou cidade desconhecidos retornam HTTP 400. Use os nomes de `/cities`
e deixe a biblioteca HTTP codificar espaços, acentos, `&` e outros caracteres.

## Respostas e erros

Consultas de CEP retornam um objeto ou `{}` com HTTP 200. `/cities` retorna uma
lista de objetos `{"nome": "..."}` ou `[]`. `/update` retorna somente os CEPs
atualizados com sucesso, como strings, por exemplo `["01001000", "41400120"]`.

`cep` e `cidade.ibge` são strings; `latitude` e `longitude` são strings decimais;
`altitude` e `cidade.ddd` são números. `logradouro`, `bairro`, `complemento`,
coordenadas e altitude podem estar ausentes. Campos internos de `cidade` podem
ser nulos. Não substitua coordenadas ausentes por zero.

| Status | Significado | Ação |
| --- | --- | --- |
| 200 | Consulta processada, inclusive resultado vazio | Verifique se há dados antes de acessar campos |
| 400 | Parâmetros inválidos ou endereço desconhecido | Leia `message` e corrija a requisição |
| 401 | Token ausente, inválido ou expirado | Confira token e prefixo do cabeçalho |
| 403 | Intervalo ou limite diário de consultas excedido | Aguarde; respeite `Retry-After` quando presente |
| 429 | Cota diária de atualização excedida | Aguarde os segundos de `Retry-After` |

Os limites de consulta são de 1 segundo entre requisições e 10 mil por dia,
por IP. Atualizações têm cotas adicionais: por padrão, 5 CEPs por token/dia
e 20 CEPs globalmente/dia, renovadas à meia-noite no horário de Brasília.
Falhas do provedor e CEPs não encontrados também consomem tentativas.
Se as tentativas elegíveis do lote não couberem na cota, nenhuma será processada.

CEPs em período de espera são ignorados sem nova tentativa: 1 dia após sucesso
ou erro interno, 30 dias após não encontrado e 1 hora após falha/limite do
provedor. A ausência de um CEP na resposta de atualização não prova que ele
seja inexistente. Não repita um POST automaticamente após timeout: ele pode ter
sido processado e consumido a cota.

Erros podem ter corpo em texto ou HTML. Todos os clientes conferem status antes
de decodificar JSON e usam timeouts. As consultas devem partir do servidor da sua
aplicação: a API não oferece CORS para chamadas diretas do navegador.

## Validação sem acessar a API

Os testes usam respostas simuladas e um servidor HTTP local, sem token real ou
consultas aos provedores. Cada comando cobre a linguagem correspondente:

```sh
python -m unittest discover -s tests -p 'test_python_bash.py' -v
php tests/test_php.php
bash tests/test_java.sh
dotnet run --project tests/dotnet/Tests.csproj
```

Para os testes PHP, PHP/cURL precisa estar instalado; os testes Java
usam o mesmo JDK e Maven do exemplo. A integração contínua executa essas quatro
verificações separadamente.

## Contribuições e outras bibliotecas

Para adicionar uma linguagem, envie uma pull request com instalação, execução,
autenticação por `CEPABERTO_TOKEN`, tratamento de erros e testes sem acesso à API.
Atualize as tabelas de linguagens e endpoints junto com o exemplo.

Existe também a biblioteca independente [cepR para R](https://cran.r-project.org/web/packages/cepR/index.html).
Ela é mantida separadamente destes exemplos.
