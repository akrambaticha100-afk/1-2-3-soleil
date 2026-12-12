# Multi-stage Production Dockerfile for 1, 2, 3, Soleil ! (React 19 + Java 25)
FROM node:24-alpine AS frontend-builder
WORKDIR /app/frontend
COPY frontend/package*.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM eclipse-temurin:25-jdk AS backend-builder
WORKDIR /app
COPY backend/src ./backend/src
COPY SudokuConsole.java ./
RUN mkdir -p /app/out && \
    find backend/src/main -name "*.java" > sources.txt && \
    javac -encoding UTF-8 -d /app/out @sources.txt && \
    javac -encoding UTF-8 -d /app/out SudokuConsole.java

FROM eclipse-temurin:25-jre
WORKDIR /srv/soleil
COPY --from=backend-builder /app/out ./classes
COPY --from=frontend-builder /app/frontend/dist ./static
ENV PORT=8080
ENV SOLEIL_STATIC_DIR=/srv/soleil/static
ENV SOLEIL_DATA_FILE=/srv/soleil/data/leaderboard.json
EXPOSE 8080
CMD ["java", "-cp", "/srv/soleil/classes", "com.soleil.SoleilServerMain"]
