# syntax=docker/dockerfile:1

# Stage 1: Build React/Vite frontend (build context: apps/web)
FROM node:20-alpine AS builder
WORKDIR /workspace

# Leave empty when using nginx /api/ reverse proxy on the same origin
ARG VITE_API_BASE_URL=
ENV VITE_API_BASE_URL=${VITE_API_BASE_URL}

COPY package.json package-lock.json ./
RUN npm ci

COPY index.html tsconfig.json vite.config.ts ./
COPY public ./public
COPY src ./src
RUN npm run build

# Stage 2: Serve SPA + Reverse Proxy with nginx
FROM nginx:1.27-alpine AS runtime

COPY --from=builder /workspace/dist /usr/share/nginx/html
COPY nginx.conf.template /etc/nginx/templates/default.conf.template

ENV PORT=8080
ENV API_UPSTREAM=http://localhost:8080
ENV NGINX_ENVSUBST_FILTER="^(PORT|API_UPSTREAM)$"

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
  CMD wget -qO- "http://127.0.0.1:${PORT}/healthz" || exit 1

CMD ["nginx", "-g", "daemon off;"]
