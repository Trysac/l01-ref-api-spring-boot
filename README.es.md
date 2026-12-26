# Aforo API · Java / Spring Boot

[English](README.md) · [Contrato (r1-aforo-spec 2.0.0)](https://github.com/Trysac/r1-aforo-spec) ·
[Decisiones](docs/adr/) · [Informe de desarrollo](docs/development-report.md)

> **El contrato aún no es público.** Vive con su suite de conformidad en `r1-aforo-spec`, por ahora un repositorio
> privado: sus enlaces dan 404, y los comandos que lo descargan (`make setup`, los perfiles de conformidad) solo
> le funcionan al dueño. Los resultados de abajo salen de corridas locales, con su evidencia en este repositorio.

La **implementación piloto** de Aforo, una API de reservas con cupo (charlas, talleres,
salas, clases) que diez implementaciones de R1 construyen a partir de un mismo contrato.
Java 25, Spring Boot 4.2, hilos virtuales, JPA/Hibernate 7, Flyway, PostgreSQL 18 (H2 en modo
PostgreSQL para local-lite). Nunca vende más plazas de las que existen: la decisión de reserva
se toma con un bloqueo pesimista sobre la fila del evento.

## Resultado en el marcador

<!-- metrics:start -->
| Comprobación (suite de conformidad Aforo 2.0.0, local-lite, `evidence/2026-11-21/`) | Resultado |
|---|---|
| Aceptación Hurl | 63/63 archivos, 1.622 aserciones |
| Carrera (300 clientes, 50 plazas, lista de espera) | exacta: 50 confirmadas, 25 en espera, 225 `event-full` |
| Schemathesis (500 ejemplos por operación) | 0 fallos |
| Capa de seguridad (roles, inquilinos, JWT falsificados, límites, CSV, modo prueba, enumeración de emails) | 148/148 |
| Webhooks · Newman | 6/6 · 106/106 |
| Pruebas propias · cobertura de líneas | 147 pruebas · 94,4 % (JaCoCo, umbral 85 %) |
| Carrera propia (500 hilos virtuales) | exacta 50 / 25 / 425 |
| Fase Docker (`docs/docker-phase.md`) | suite completa 379/379 en PostgreSQL 18 (imágenes JVM y nativa) · ZAP 0 High, 0 Medium |
<!-- metrics:end -->

## Inicio en 3 comandos

```bash
make setup     # dependencias, checkout fijado de la spec (.aforo-spec en v2.0.0), hook pre-push
make run       # API en modo prueba en 127.0.0.1:20180 (reloj fijo, H2 con semilla)
make e2e       # suite de conformidad completa contra un jar recién construido
```

Requisitos: JDK 25 (`JAVA_HOME`), `uv` y Node 22+ para la suite. Sin Docker en local-lite.

Pruebas: `make test` (unitarias, de slice y de arquitectura, con cobertura); gate local completo: `make ci`.

## Arquitectura

Capas `web → application → domain`, con `infrastructure` implementando los puertos;
ArchUnit verifica que el dominio solo dependa del JDK y que `web` no toque JPA. El
diagrama está en el [README en inglés](README.md#architecture).

## Estrategia de concurrencia

**Bloqueo pesimista de fila** ([ADR-0001](docs/adr/0001-pessimistic-row-lock.md)): reservar,
cancelar, registrar asistencia, publicar, cancelar el evento y cambiar el aforo bloquean
primero la fila del evento (`SELECT … FOR UPDATE`), recalculan contadores, deciden y
escriben; la promoción FIFO ocurre en la misma transacción. Los webhooks salen por un outbox
transaccional, así que ninguna llamada remota ocurre con el bloqueo tomado.

## Decisiones

Registros MADR en [`docs/adr/`](docs/adr/) (0001–0010); los que se apartan de la ficha llevan
la marca `revisable-por-miguel`.

## Puertos

| Puerto (127.0.0.1) | Uso |
|---|---|
| 20180 | API en modo prueba |
| 20181 | API sin modo prueba (`--non-test-target`) |
| 20190 | receptor de webhooks de las pruebas propias |

## Cómo se construyó

Por agentes de IA (Claude Code) bajo un protocolo escrito: un orquestador y agentes acotados
de escritura y revisión. Como piloto abrió 18 issues de spec en `r1-aforo-spec`. Costo,
tiempo y cada error están en [`devlog/`](devlog/) y en el
[informe de desarrollo](docs/development-report.md).

## Limitaciones

- Local-lite usa H2; el comportamiento propio de PostgreSQL 18 se verifica en la fase Docker.
- Las imágenes (Dockerfile con Temurin JRE, Paketo JVM y nativa GraalVM) se construyen en local, sin
  publicar (GHCR necesita un token). La nativa exporta trazas pero no métricas OTLP (ADR-0009).
- Un evento muy disputado serializa sus reservas por diseño.

## Trabaja conmigo

¿Necesitas que alguien lea y evalúe un código Java empresarial (transacciones, bloqueos,
N+1)? Encontrarás el contacto en el hub del portafolio.

Licencia: [MIT](LICENSE).

## Cómo verificar

Requisitos: JDK 25, Python 3.12, uv, Node 24 y `make` (en Windows, Git Bash).

```bash
make setup   # revisa herramientas y dependencias
make spec    # clona r1-aforo-spec en la etiqueta fijada dentro de .aforo-spec e instala sus herramientas
make ci      # compilación, pruebas, umbral JaCoCo, perfil de conformidad rápido, escaneo de secretos
```

Esperado: `make ci` termina con `conclusion: success`; el perfil rápido de conformidad da 273 aprobadas, 0 fallidas. Nota para Windows: la capa Hurl pasa unas 65 rutas a `hurl`; si `.aforo-spec` está en una ruta muy larga, `hurl.cmd` supera el límite de 8191 caracteres de `cmd.exe`. Clona en una ruta corta o pon `hurl.exe` (de `.aforo-spec/node_modules/@orangeopensource/hurl/dist`) en el `PATH` y quita los shims `.cmd`.
