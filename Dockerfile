# NexusSearch 后端镜像：仅运行时
# 前置要求：先在宿主机执行 mvn package 产出 target/nexus-search.jar，
#           容器内不再做任何构建/下载依赖
FROM eclipse-temurin:17-jre
WORKDIR /app
# Google 等 JS 页面需要浏览器渲染；镜像内安装 Chrome，供爬虫兜底使用。
RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates wget xvfb \
    && wget -q -O /tmp/google-chrome.deb https://dl.google.com/linux/direct/google-chrome-stable_current_amd64.deb \
    && apt-get install -y --no-install-recommends /tmp/google-chrome.deb \
    && printf '#!/bin/sh\nexec xvfb-run -a /usr/bin/google-chrome "$@"\n' > /usr/local/bin/nexus-chrome \
    && chmod +x /usr/local/bin/nexus-chrome \
    && rm -rf /var/lib/apt/lists/* /tmp/google-chrome.deb
COPY docker/fonts/SimHei.ttf /usr/share/fonts/truetype/SimHei.ttf
RUN fc-cache -f
# 安全基线：非 root 运行
RUN groupadd -r nexus && useradd -r -g nexus nexus \
    && mkdir -p /app/uploads /app/browser-profiles \
    && chown -R nexus:nexus /app/uploads /app/browser-profiles
COPY target/nexus-search.jar app.jar
USER nexus
EXPOSE 8101
ENTRYPOINT ["java", "-jar", "app.jar", "--spring.profiles.active=prod"]
