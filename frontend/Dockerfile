# NexusSearch 前端镜像：仅运行时
# 前置要求：先在宿主机 frontend 目录执行 npm ci && npm run build 产出 dist/，
#           容器内不再做任何构建/下载依赖
FROM nginx:alpine
COPY dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
EXPOSE 80
