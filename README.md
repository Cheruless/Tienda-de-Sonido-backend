# Tienda-de-Sonido-backend

Monorepo de 4 microservicios Spring Boot que implementa el backend completo de la tienda de instrumentos musicales **Sonido Vivo**: identidad con JWT, catálogo de productos, carrito por usuario y compra con descuento atómico de stock.

## Funcionalidades

- **Identidad** (`auth-service`): registro y login con correo y contraseña (BCrypt), roles `ADMIN` / `CLIENTE`, emisión de JWT (HS256, `sub` = email, exp 1h) y gestión de usuarios (solo `ADMIN`).
- **Catálogo** (`catalog-service`): productos y categorías de lectura pública; CRUD de `ADMIN`; registro de venta con **descuento atómico de stock** en una sola transacción.
- **Carrito** (`cart-service`): carrito por usuario con snapshot de nombre/precio al agregar, operaciones de agregar/quitar ítems y compra coordinada con catálogo.
- **Gateway** (`api-gateway`): punto de entrada único que enruta `/api/auth/**`, `/api/users/**`, `/api/productos/**`, `/api/categorias/**` y `/api/cart/**` al servicio correspondiente.
- Flujo de compra extremo a extremo: login → ver catálogo → armar carrito → comprar, con stock descontado de forma consistente.
- Seed idempotente al arrancar: 2 usuarios de prueba y catálogo con 10 categorías y 51 productos.
- **74 tests** (JUnit 5 + Mockito + AssertJ + MockMvc) repartidos en los 4 servicios.

## Stack

Java 21 · Spring Boot 4.1.2 · Spring Cloud Gateway · Spring Security (JWT: JJWT y Nimbus) · Spring Data JPA · Spring Data MongoDB · springdoc OpenAPI · PostgreSQL 16 · MySQL 8 · MongoDB 8 · Docker Compose · Maven multi-módulo

## Arquitectura

Cada servicio es dueño de sus datos (persistencia políglota). La comunicación es HTTP síncrona por DNS de Docker Compose; el gateway reenvía el header `Authorization` sin validar el token (defensa en profundidad: cada servicio protege lo suyo).

```
                     ┌──────────────────────────┐
                     │   Cliente (frontend)     │
                     └────────────┬─────────────┘
                                  │ HTTP :8080  (Authorization: Bearer <JWT>)
                     ┌────────────▼─────────────┐
                     │       api-gateway        │
                     │  enrutamiento por /api/**│
                     └──┬───────┬───────┬───────┘
    /api/auth/** ───────┘       │       └─────── /api/cart/**
    /api/users/**              │                (cart-service :8083)
                ┌───────────────▼──────────┐           │
                │      auth-service :8081  │           │ compra
                │  emite y valida identidad│           ▼
                └───────────────┬──────────┘   ┌──────────────────────┐
                                │              │   catalog-service    │
                      ┌─────────▼─────────┐    │      :8082           │
                      │  auth-db          │    │  GET público         │
                      │  PostgreSQL 16    │    │  CRUD → ADMIN        │
                      │  :5433            │    │  /venta → descuenta  │
                      └───────────────────┘    └──────────┬───────────┘
                                                          │
                                                 ┌────────▼─────────┐
                                                 │  catalog-db      │
                                                 │  MySQL 8 :3307   │
                                                 └──────────────────┘
                                 ┌────────────────────┴───────────────┐
                                 │  cart-service :8083               │
                                 │  agregar / quitar / comprar       │
                                 └────────────────────┬───────────────┘
                                                      │
                                             ┌────────▼─────────┐
                                             │  cart-db         │
                                             │  MongoDB 8 :27018│
                                             └──────────────────┘
```

### Flujo de compra

```
1) POST /api/auth/login   → auth-service: valida correo + BCrypt, emite JWT
2) GET  /api/productos    → catalog-service (público)
3) POST /api/cart/items   → cart-service: valida JWT → userId = email,
                            GET /api/productos/{id} (snapshot nombre/precio),
                            guarda en MongoDB (@Version + reintento)
4) POST /api/cart/compra  → cart-service: POST /api/productos/venta (reenvía el JWT)
                            → catalog-service descuenta stock en UNA transacción
                            (todo o nada; 409 si falta stock)
                            → cart-service vacía el carrito
```

### Roles y visibilidad

| Operación | Quién |
|---|---|
| Ver productos y categorías | cualquiera (público) |
| Crear, editar o eliminar productos/categorías | `ADMIN` |
| Registrar la venta (descuento de stock) | cualquier usuario autenticado |
| Carrito y compra | cualquier usuario autenticado (solo el suyo) |
| Gestión de usuarios | `ADMIN` |

## Cómo ejecutarlo

Requisitos: Docker y Docker Compose.

```bash
git clone https://github.com/Cheruless/Tienda-de-Sonido-backend.git
cd Tienda-de-Sonido-backend
cp .env.example .env       # ajusta JWT_SECRET (>= 32 caracteres)
docker compose up -d --build
```

`docker compose` levanta 7 contenedores: 3 bases de datos (con healthchecks) y 4 servicios, con `depends_on` condicionales y volúmenes persistentes. El archivo `.env` está ignorado por git; `.env.example` es la plantilla.

| Servicio | URL | Base de datos |
|---|---|---|
| api-gateway | http://localhost:8080 | — (sin estado) |
| auth-service | http://localhost:8081 | PostgreSQL 16 (`auth_db`) |
| catalog-service | http://localhost:8082 | MySQL 8 (`tienda_catalogo`) |
| cart-service | http://localhost:8083 | MongoDB 8 (`carts`) |

Usuarios iniciales del seed de auth: `admin@sonidovivo.cl` / `Admin123Password` (`ADMIN`) y `demo@sonidovivo.cl` / `Demo123Password` (`CLIENTE`). El catálogo se siembra con 10 categorías y 51 productos.

Para ejecutar los tests (por servicio o en conjunto):

```bash
./auth-service/mvnw -pl . test   # desde la raíz de cada servicio
# o desde la raíz del monorepo:
mvn verify
```

## Decisiones técnicas

1. **Persistencia políglota, cada servicio es dueño de sus datos.** PostgreSQL relacional para usuarios/roles, MySQL relacional para productos con FK a categorías y restricciones únicas, MongoDB documental para el carrito (un documento por carrito con ítems embebidos). Es una decisión deliberada de aprendizaje: más complejidad operativa a cambio de dominar tres motores y el patrón database-per-service.
2. **Monorepo con `pom.xml` agregador.** El root declara los 4 módulos; cada servicio tiene su `Dockerfile` multi-stage (build Maven → JRE 21) y se buildea/testea por separado (`./mvnw -pl <servicio> test`) o en conjunto (`./mvnw verify`).
3. **JWT HS256 con secreto compartido por variable de entorno.** `auth-service` firma; `catalog` y `cart` verifican con el mismo `JWT_SECRET` (nunca commiteado). Es el esquema más simple para un solo host; la rampa de salida a RS256 + JWKS queda como deuda. El gateway **no** valida el token: solo enruta y reenvía `Authorization`.
4. **Consistencia de la compra sin overselling.** `ProductoRepository.descontarStock()` usa `UPDATE ... WHERE stock >= :cantidad` (0 filas si no alcanza) dentro de una transacción `@Transactional` — todo o nada. Solo si catálogo confirma, cart vacía el carrito. El carrito usa `@Version` (optimistic locking) + reintento + índice único en `userId` para no perder escrituras concurrentes.
5. **`ddl-auto: update` + seeders idempotentes** como comodidad de desarrollo. No hay migraciones Flyway/Liquibase; se deja como mejora futura.

## Qué aprendí / próximos pasos

Aprendí a diseñar un sistema de microservicios con punto de entrada único (Spring Cloud Gateway), a aplicar persistencia políglota con ownership de datos, a manejar concurrencia en MongoDB (`@Version`, reintentos, índices únicos) y a garantizar consistencia transaccional entre servicios en el flujo de compra (descuento atómico de stock + compensación). También a trabajar en equipo con Scrum y autoría repartida por servicio.

Próximos pasos: migrar el esquema a Flyway/Liquibase en lugar de `ddl-auto: update`, mover JWT a RS256 con JWKS, y agregar CI que ejecute `mvn verify` en los 4 módulos.

## Autor y colaboradores

| Rol | Persona |
|---|---|
| Scrum Master y desarrollador | Exequiel Pulgar |
| Desarrollador | Fabian Valencia |
| Desarrollador | Jordan Quezada |

| Servicio | Autor |
|---|---|
| `cart-service` | Exequiel Pulgar |
| `catalog-service` | Fabian Valencia |
| `auth-service` | Jordan Quezada |
| `api-gateway` | Exequiel Pulgar, Fabian Valencia y Jordan Quezada |
