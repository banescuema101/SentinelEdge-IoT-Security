# Dockerfile cu multi-stage build
# prima parte este o unealta grea care fabrica aplicatia
# iar a doua, doar ia produsul finit (fisierul .jar) si il ruleaza
# lasand in urma codul sursa si uneltele inutile.

# pornesc de la o imagine linux usoara (alpine)
# care are deja instalate Maven 3.9.9 si compilatorul java 21
# si i am atribuit eticheta de build
FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
# creez  si intru in folder-ul /app din interiorul containerului
WORKDIR /app
# copiez doar fisierul pom.xml de pe laptopul meu, in /app
COPY pom.xml .
# mai jos, se descarca TOATE librariile din pom.xml
RUN mvn dependency:go-offline -B
# copiez /src (tot codul + application.yml) in container
COPY src ./src
# mai jos, se compileaza codul Java si il impacheteaza intr-un fisier executabil -> .jar
# (in folderul /app/target)
RUN mvn clean package -DskipTests -B

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
# -> aplicatia din interior, asculta pe portul 8081
# vice-versa, pt telemetry_ingestion_service am pus-o pe 8082
EXPOSE 8081
# rulez aplciatia springboot
ENTRYPOINT ["java", "-jar", "app.jar"]