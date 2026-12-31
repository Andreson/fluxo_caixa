# Uma imagem por serviço: docker build --build-arg MODULO=core-api backend
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -T1C package -DskipTests

FROM eclipse-temurin:25-jre AS camadas
ARG MODULO
WORKDIR /extrair
COPY --from=build /src/${MODULO}/target/${MODULO}.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --destination camadas

FROM eclipse-temurin:25-jre
WORKDIR /app
# Dependências mudam menos que o código e ficam em camadas próprias.
COPY --from=camadas /extrair/camadas/dependencies/ ./
COPY --from=camadas /extrair/camadas/spring-boot-loader/ ./
COPY --from=camadas /extrair/camadas/snapshot-dependencies/ ./
COPY --from=camadas /extrair/camadas/application/ ./
# Numérico, para o Kubernetes conseguir comprovar que não é root.
USER 10001:10001
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-jar", "app.jar"]
