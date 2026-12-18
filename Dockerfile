FROM node:24-bookworm-slim AS build
WORKDIR /app

COPY package.json package-lock.json ./
RUN npm ci

COPY index.html jsconfig.json vite.config.js uno.config.js ./
COPY public/ public/
COPY src/ src/

ARG VITE_KAKAO_MAP_APP_KEY=""
ARG VITE_PORTONE_STORE_ID=""
ARG VITE_PORTONE_CHANNEL_KEY=""
ENV VITE_API_BASE_URL=/api \
    VITE_API_MODE=api \
    VITE_MOCK_DRIVER_IDENTITY=false

RUN npm run build

FROM caddy:2.11-alpine
COPY --from=build /app/dist/ /srv/
COPY Caddyfile /etc/caddy/Caddyfile
