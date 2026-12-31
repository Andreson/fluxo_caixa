FROM node:24-alpine AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --ignore-scripts --no-audit --no-fund
COPY . .
# Endereço público do provedor de identidade; entra no código e na política de segurança (CSP).
ARG VITE_OIDC_AUTHORITY=https://localhost:9443/realms/fluxo-caixa
RUN npm run build && sed -i "s#__IDP__#$(echo "$VITE_OIDC_AUTHORITY" | cut -d/ -f1-3)#g" nginx.conf

# Já roda sem root (uid 101).
FROM nginxinc/nginx-unprivileged:stable-alpine
COPY --from=build /src/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /src/dist /usr/share/nginx/html
USER 101:101
