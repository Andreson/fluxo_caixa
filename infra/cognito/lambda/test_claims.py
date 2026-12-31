import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import claims  # noqa: E402


class ClaimsHandlerTest(unittest.TestCase):
    def test_mapeia_empresa_perfis_e_usuario_nos_dois_tokens(self):
        evento = {
            "userName": "gerente.a",
            "request": {
                "userAttributes": {
                    "custom:empresa_id": "11111111-1111-4111-8111-111111111111",
                    "preferred_username": "gerente.a.custom",
                },
                "groupConfiguration": {
                    "groupsToOverride": ["GERENTE", "OUTRO_GRUPO", "OPERADOR"],
                },
            },
        }

        resultado = claims.handler(evento, None)
        detalhes = resultado["response"]["claimsAndScopeOverrideDetails"]
        esperado = {
            "roles": ["GERENTE", "OPERADOR"],
            "preferred_username": "gerente.a.custom",
            "empresa_id": "11111111-1111-4111-8111-111111111111",
        }

        self.assertEqual(detalhes["idTokenGeneration"]["claimsToAddOrOverride"], esperado)
        self.assertEqual(detalhes["accessTokenGeneration"]["claimsToAddOrOverride"], esperado)

    def test_usa_username_quando_preferred_username_ausente(self):
        evento = {
            "userName": "operador.a",
            "request": {
                "userAttributes": {
                    "custom:empresa_id": "11111111-1111-4111-8111-111111111111",
                },
                "groupConfiguration": {
                    "groupsToOverride": ["OPERADOR"],
                },
            },
        }

        resultado = claims.handler(evento, None)
        override = resultado["response"]["claimsAndScopeOverrideDetails"]["accessTokenGeneration"]["claimsToAddOrOverride"]

        self.assertEqual(override["preferred_username"], "operador.a")
        self.assertEqual(override["roles"], ["OPERADOR"])

    def test_omite_empresa_e_retorna_roles_vazias_quando_ausentes(self):
        evento = {
            "userName": "sem.perfil",
            "request": {
                "userAttributes": {},
                "groupConfiguration": {
                    "groupsToOverride": ["ADMIN_EXTERNO"],
                },
            },
        }

        resultado = claims.handler(evento, None)
        override = resultado["response"]["claimsAndScopeOverrideDetails"]["idTokenGeneration"]["claimsToAddOrOverride"]

        self.assertNotIn("empresa_id", override)
        self.assertEqual(override["roles"], [])
        self.assertEqual(override["preferred_username"], "sem.perfil")


if __name__ == "__main__":
    unittest.main()
