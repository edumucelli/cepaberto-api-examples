#!/usr/bin/env bash
set -euo pipefail

# Uma operação por execução. Aguarde pelo menos 1 segundo entre requisições.
usage() {
  printf '%s\n' 'Uso: api.sh cep CEP | nearest LAT LNG | address UF CIDADE [LOGRADOURO] [BAIRRO] | cities UF | update CEP,CEP' >&2
  exit 2
}

[[ $# -ge 1 ]] || usage
operation=$1
shift
curl_args=(--fail-with-body --show-error --silent --connect-timeout 5 --max-time 60
  --dump-header /dev/stderr
  --header "Authorization: Token token=${CEPABERTO_TOKEN:?Defina CEPABERTO_TOKEN}")

case "$operation" in
  cep)
    [[ $# -eq 1 ]] || usage
    curl_args+=(--get --data-urlencode "cep=$1")
    ;;
  nearest)
    [[ $# -eq 2 ]] || usage
    curl_args+=(--get --data-urlencode "lat=$1" --data-urlencode "lng=$2")
    ;;
  address)
    [[ $# -ge 2 && $# -le 4 ]] || usage
    curl_args+=(--get --data-urlencode "estado=$1" --data-urlencode "cidade=$2")
    [[ $# -lt 3 ]] || curl_args+=(--data-urlencode "logradouro=$3")
    [[ $# -lt 4 ]] || curl_args+=(--data-urlencode "bairro=$4")
    ;;
  cities)
    [[ $# -eq 1 ]] || usage
    curl_args+=(--get --data-urlencode "estado=$1")
    ;;
  update)
    [[ $# -eq 1 ]] || usage
    curl_args+=(--data-urlencode "ceps=$1")
    ;;
  *) usage ;;
esac

# Status e Retry-After vão para stderr; o corpo da resposta vai para stdout.
exec curl "${curl_args[@]}" "https://www.cepaberto.com/api/v3/$operation"
