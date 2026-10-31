"""Cliente de exemplo da API V3. Execute uma operação por vez; veja README.md."""

import argparse
import json
import os
import sys

import requests


class CepAberto:
    def __init__(self, token=None, session=None):
        self.token = token or os.environ.get("CEPABERTO_TOKEN")
        if not self.token:
            raise ValueError("Defina a variável de ambiente CEPABERTO_TOKEN")
        self.session = session or requests.Session()

    def _request(self, method, endpoint, **kwargs):
        response = self.session.request(
            method,
            f"https://www.cepaberto.com/api/v3/{endpoint}",
            headers={"Authorization": f"Token token={self.token}"},
            timeout=(5, 60),
            **kwargs,
        )
        # Erros podem ser texto/HTML. Preserve status e cabeçalhos na exceção.
        response.raise_for_status()
        return response.json()

    def search_by_cep(self, cep):
        return self._request("GET", "cep", params={"cep": cep})

    def search_nearest(self, lat, lng):
        return self._request("GET", "nearest", params={"lat": lat, "lng": lng})

    def search_by_address(self, estado, cidade, logradouro=None, bairro=None):
        if bairro and not logradouro:
            raise ValueError("bairro requer logradouro")
        return self._request("GET", "address", params={
            "estado": estado, "cidade": cidade,
            "logradouro": logradouro, "bairro": bairro,
        })

    def search_cities(self, estado):
        return self._request("GET", "cities", params={"estado": estado})

    def update_ceps(self, ceps):
        return self._request("POST", "update", data={"ceps": ",".join(ceps)})


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="operation", required=True)
    commands.add_parser("cep").add_argument("cep")
    nearest = commands.add_parser("nearest")
    nearest.add_argument("lat", type=float)
    nearest.add_argument("lng", type=float)
    address = commands.add_parser("address")
    address.add_argument("estado")
    address.add_argument("cidade")
    address.add_argument("logradouro", nargs="?")
    address.add_argument("bairro", nargs="?")
    commands.add_parser("cities").add_argument("estado")
    commands.add_parser("update").add_argument("ceps", help="CEPs separados por vírgula")
    args = parser.parse_args()

    try:
        with requests.Session() as session:
            api = CepAberto(session=session)
            if args.operation == "cep":
                result = api.search_by_cep(args.cep)
            elif args.operation == "nearest":
                result = api.search_nearest(args.lat, args.lng)
            elif args.operation == "address":
                result = api.search_by_address(args.estado, args.cidade, args.logradouro, args.bairro)
            elif args.operation == "cities":
                result = api.search_cities(args.estado)
            else:
                result = api.update_ceps(args.ceps.split(","))
        print(json.dumps(result, ensure_ascii=False, indent=2))
        return 0
    except requests.HTTPError as error:
        response = error.response
        print(f"HTTP {response.status_code}: {response.text[:400]}", file=sys.stderr)
        if response.headers.get("Retry-After"):
            print(f"Retry-After: {response.headers['Retry-After']} segundos", file=sys.stderr)
        return 1
    except (requests.RequestException, ValueError) as error:
        print(str(error), file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
