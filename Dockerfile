# syntax=docker/dockerfile:1

# ============================================================
# 阶段 1：构建前端（Vue3 + Vite）
# 说明：vite.config.js 已把产物输出到
#       ../hearing-assist-backend-system/src/main/resources/static，
#       故本阶段结束后产物位于 /build/hearing-assist-backend-system/... 下。
# ============================================================
FROM node:20-alpine AS frontend-build
WORKDIR /build/hearing-assist-frontend
COPY hearing-assist-frontend/package*.json ./
RUN npm ci
COPY hearing-assist-frontend/ ./
RUN npm run build

# ============================================================
# 阶段 2：构建后端（Spring Boot），并把前端产物并入 static
# 说明：application.yml 被 .dockerignore 排除，镜像内不含真实密钥，
#       运行时全部配置由 docker-compose 通过环境变量注入。
# ============================================================
FROM maven:3.9-eclipse-temurin-17 AS backend-build
WORKDIR /build/hearing-assist-backend-system
COPY hearing-assist-backend-system/pom.xml ./
COPY hearing-assist-backend-system/src ./src
COPY --from=frontend-build /build/hearing-assist-backend-system/src/main/resources/static ./src/main/resources/static
# 用阿里云镜像替代 Maven Central：CI 出口 IP 被 429 限流时会导致构建随机失败
COPY maven-settings.xml /root/.m2/settings.xml
RUN mvn -B -s /root/.m2/settings.xml -DskipTests package

# ============================================================
# 阶段 3：运行（仅含 JRE 与可执行 jar，单端口 8080 同时提供页面与接口）
# ============================================================
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=backend-build /build/hearing-assist-backend-system/target/hearing-assist-backend-0.0.1-SNAPSHOT.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]