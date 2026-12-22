FROM node:22-bookworm-slim AS build
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY . .
RUN npm run build

FROM nginx:stable-alpine
RUN mkdir -p /etc/nginx/upstreams && echo 'upstream cricket_sockets { zone socket_pool 64k; server backend:8080 resolve; }' > /etc/nginx/upstreams/hubs.conf
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
