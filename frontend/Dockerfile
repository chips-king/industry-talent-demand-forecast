# syntax=docker/dockerfile:1

FROM node:24.15.0-bookworm-slim AS builder

ARG VITE_API_BASE_URL=""

ENV CI=true \
    COREPACK_ENABLE_DOWNLOAD_PROMPT=0 \
    PNPM_HOME="/pnpm" \
    PATH="/pnpm:$PATH" \
    VITE_API_BASE_URL="${VITE_API_BASE_URL}"

WORKDIR /workspace

# Enable Corepack and pin pnpm matching repository baseline (lockfileVersion 9.0)
RUN corepack enable && corepack prepare pnpm@10.26.0 --activate

# 1. Copy dependency manifests first for optimal Docker layer caching
COPY package.json pnpm-lock.yaml ./

# Install locked dependencies using a BuildKit cache mount for the pnpm store
RUN --mount=type=cache,id=pnpm,target=/pnpm/store \
    pnpm install --frozen-lockfile --store-dir /pnpm/store

# 2. Copy build configuration and application source files
COPY index.html tsconfig.json vite.config.ts vitest.config.ts ./
COPY src ./src

# Type-check and build static bundle, verify entry HTML, and normalize read-only permissions
RUN set -eu; \
    pnpm run build; \
    test -f /workspace/dist/index.html; \
    find /workspace/dist -type d -exec chmod 0555 {} +; \
    find /workspace/dist -type f -exec chmod 0444 {} +


FROM nginx/nginx-unprivileged:1.28.2-alpine AS runtime

LABEL org.opencontainers.image.description="Production static runtime image for Vue 3 Vite SPA"

# Remove stock default web content and site config, then install template, entrypoint hook, and static assets
USER root
RUN rm -rf /usr/share/nginx/html/* /etc/nginx/conf.d/default.conf

COPY --chown=0:101 --chmod=0440 nginx.conf /etc/nginx/templates/default.conf.template
COPY --chown=0:101 --chmod=0550 <<'EOF' /docker-entrypoint.d/15-configure-api-proxy.envsh
#!/bin/sh
API_UPSTREAM="${API_UPSTREAM:-http://host.docker.internal:8080}"
API_UPSTREAM="${API_UPSTREAM%/}"
export API_UPSTREAM

if [ -z "${NGINX_RESOLVER:-}" ]; then
  NGINX_RESOLVER="$(awk '/^nameserver[[:space:]]+/ { addr = $2; if (addr ~ /:/) addr = "[" addr "]"; printf "%s%s", (count++ ? " " : ""), addr }' /etc/resolv.conf 2>/dev/null || true)"
fi
NGINX_RESOLVER="${NGINX_RESOLVER:-127.0.0.11}"
export NGINX_RESOLVER
EOF
COPY --from=builder --chown=0:101 /workspace/dist /usr/share/nginx/html

ENV API_UPSTREAM="http://host.docker.internal:8080" \
    NGINX_ENVSUBST_FILTER="^(API_UPSTREAM|NGINX_RESOLVER)$"

WORKDIR /usr/share/nginx/html

EXPOSE 8080

USER 101:101

ENTRYPOINT ["/docker-entrypoint.sh"]
CMD ["nginx", "-g", "daemon off;"]
