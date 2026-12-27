# syntax=docker/dockerfile:1

# Stage 1: Build React/Vite frontend (build context: apps/web)
FROM node:20-alpine AS builder
WORKDIR /workspace

ARG VITE_API_BASE_URL=
ENV VITE_API_BASE_URL=${VITE_API_BASE_URL}

COPY package.json package-lock.json ./
RUN npm ci

COPY index.html tsconfig.json vite.config.ts ./
COPY src ./src
RUN npm run build

# Stage 2: Serve static SPA with nginx
FROM nginx:1.27-alpine AS runtime

COPY --from=builder /workspace/dist /usr/share/nginx/html

ENV PORT=8080

RUN printf 'server {\n\
  listen ${PORT};\n\
  server_name _;\n\
  root /usr/share/nginx/html;\n\
  index index.html;\n\
  location / {\n\
    try_files $uri $uri/ /index.html;\n\
  }\n\
}\n' > /etc/nginx/templates/default.conf.template

EXPOSE 8080

CMD ["nginx", "-g", "daemon off;"]
