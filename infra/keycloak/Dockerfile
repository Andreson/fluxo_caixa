# Keycloak com o tema do sistema, para o ECS (infra/ecs/conteineres). O ambiente local usa a imagem original.
FROM quay.io/keycloak/keycloak:26.8.4
# Opções de construção: ficam gravadas e deixam a partida mais rápida.
ENV KC_DB=postgres KC_CACHE=local KC_HEALTH_ENABLED=true KC_HTTP_RELATIVE_PATH=/auth \
    KC_HTTP_MANAGEMENT_RELATIVE_PATH=/ KC_HTTP_MANAGEMENT_SCHEME=http
COPY --chown=1000:0 tema /opt/keycloak/themes/fluxo-caixa
RUN /opt/keycloak/bin/kc.sh build
