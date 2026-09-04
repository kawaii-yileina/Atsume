# NexusSearch 后端镜像：仅运行时
# 前置要求：先在宿主机执行 mvn package 产出 target/nexus-search.jar，
#           容器内不再做任何构建/下载依赖
FROM eclipse-temurin:17-jre
WORKDIR /app
# 安全基线：非 root 运行
RUN groupadd -r nexus && useradd -r -g nexus nexus
COPY target/nexus-search.jar app.jar
USER nexus
EXPOSE 8101
ENTRYPOINT ["java", "-jar", "app.jar", "--spring.profiles.active=prod"]
