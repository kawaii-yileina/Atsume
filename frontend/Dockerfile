# 前端构建阶段：每次构建都从当前源码生成 dist，避免误用旧产物。
FROM node:22-alpine AS build

WORKDIR /app

COPY package.json package-lock.json ./
RUN npm ci

COPY . .
RUN npm run build

# 固定 1.27：最新 nginx:alpine(1.31+) 在 CentOS7 老内核(3.10) 上写 /run/nginx.pid 会 EPERM
FROM nginx:1.27-alpine

COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf

EXPOSE 80
