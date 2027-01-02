# 03 — Repository Structure

```text
E:\Nexora v.1
├── apps/
│   ├── api/                                # Spring Boot 3.3.5 Modular Monolith
│   │   ├── pom.xml
│   │   ├── Dockerfile
│   │   └── src/
│   │       ├── main/java/com/flownexus/
│   │       │   ├── FlowNexusApplication.java
│   │       │   ├── sharedkernel/           # Cross-cutting contracts, security, mail, outbox, web
│   │       │   └── modules/                # 16 domain/support modules
│   │       ├── main/resources/
│   │       │   ├── application.yml / -dev.yml / -prod.yml
│   │       │   ├── db/migration/           # V1-V10, V12-V14, V16-V17, V19-V21, V23-V27
│   │       │   └── db/postgresql/          # V11, V15, V18, V22
│   │       └── test/java/com/flownexus/    # Unit, ArchUnit, H2, PostgreSQL 16 tests
│   └── web/                                # React 18 + TS + Vite SPA
│       ├── package.json / Dockerfile / nginx.conf
│       └── src/
│           ├── api/client.ts               # Centralized typed REST client
│           ├── context/AuthContext.tsx
│           ├── pages/                      # 9 routed pages
│           └── components/                 # 14 reusable UI panels/modals
├── docs/
│   ├── architecture/                       # Master Guide, Blueprints, LLD-02/03/04, Decisions
│   ├── implementation/                     # P-0A through P-5 implementation reports
│   └── production-readiness/               # Phase 0-9 production readiness & traceability
├── infra/docker-compose.yml
└── render.yaml
```
