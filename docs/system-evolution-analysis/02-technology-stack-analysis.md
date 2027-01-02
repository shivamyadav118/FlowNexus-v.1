# 02 — Technology Stack Analysis

| Layer | Technology / Library | Verified Version / Source |
|---|---|---|
| **Language** | Java | `21` (`apps/api/pom.xml`) |
| **Backend Framework** | Spring Boot | `3.3.5` (`spring-boot-starter-web`, `security`, `data-jpa`, `validation`, `mail`) |
| **Build Tool** | Apache Maven | `apps/api/pom.xml` |
| **Database** | PostgreSQL / H2 (test) | PostgreSQL `16.14`, H2 `2.2.224` (`test` scope) |
| **Migrations** | Flyway | `flyway-core` + `flyway-database-postgresql` (`V1`–`V27`) |
| **ORM / Persistence** | Hibernate ORM / Spring Data JPA | `6.5.3.Final`, `open-in-view: false`, `ddl-auto: validate` |
| **Auth / JWT** | JJWT (`jjwt-api/impl/jackson`) | `0.12.6`, BCrypt password hashing |
| **Export Engine** | Apache POI (`poi-ooxml`) & OpenPDF | `5.2.5` (`SXSSFWorkbook`), `1.3.39` |
| **Architecture Tests** | ArchUnit (`archunit-junit5`) | `1.3.0` (`ModuleBoundaryTest`) |
| **Frontend** | React + TypeScript + Vite | React `^18.3.1`, `react-router-dom ^7.18.7`, TS `^5.6.2`, Vite `^5.4.10` |
| **Deployment** | Docker + Nginx + Render | `render.yaml`, `apps/api/Dockerfile`, `apps/web/Dockerfile`, `infra/docker-compose.yml` |
