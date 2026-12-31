"""Trigger Pre Token Generation (V2_0) do Amazon Cognito.

Replica os mappers do Keycloak (infra/keycloak/realm-fluxo-caixa.json):
- custom:empresa_id -> empresa_id (ID Token e Access Token)
- grupos OPERADOR/GERENTE -> roles (ID Token e Access Token)
- preferred_username (ou userName) -> preferred_username (ID Token e Access Token)
"""

PERFIS_PERMITIDOS = ("OPERADOR", "GERENTE")


def handler(event, _context):
    requisicao = event.get("request", {})
    atributos = requisicao.get("userAttributes", {}) or {}
    grupos = (requisicao.get("groupConfiguration", {}) or {}).get("groupsToOverride", []) or []

    roles = [g for g in grupos if g in PERFIS_PERMITIDOS]
    claims = {
        "roles": roles,
        "preferred_username": atributos.get("preferred_username") or event.get("userName", ""),
    }

    empresa_id = atributos.get("custom:empresa_id")
    if empresa_id:
        claims["empresa_id"] = empresa_id

    event["response"] = {
        "claimsAndScopeOverrideDetails": {
            "idTokenGeneration": {
                "claimsToAddOrOverride": claims,
            },
            "accessTokenGeneration": {
                "claimsToAddOrOverride": claims,
            },
        }
    }
    return event
