# ourcar-shop-sales-service

Serviço de pedidos e retirada com Java 21, Spring Boot 3.5.16, PostgreSQL, Liquibase e SQS. O contexto `order` separa regras e portas em `core`, adaptação em `interfaceadapter` e `presenter`, e Spring MVC, segurança, JPA e AWS SDK em `infrastructure`.

## API

| Método e rota | Acesso | Comportamento |
| --- | --- | --- |
| `POST /api/v1/orders` | `CUSTOMER` com e-mail informado no JWT | `201`, `Location` e pedido `PENDING`. Exige `Idempotency-Key` e corpo `{"vehicleUnitId":"<UUID>"}`. |
| `GET /api/v1/orders/{id}` | Comprador dono ou `ADMIN` | `200` e estado atual. Para outro comprador, `404`. |
| `POST /api/v1/orders/{id}/cancel` | Comprador dono ou `ADMIN` | `202` após registrar a desistência. Repetição antes da retirada devolve `202` sem enfileirar outra compensação. Após a retirada, retorna `409`. |
| `PATCH /api/v1/orders/{id}/pickup` | `ADMIN` | `200` e estado `REMOVED` quando o pedido está em `WAITING_PICKUP` sem desistência registrada. Outros estados retornam `409`. |

Use o `accessToken` emitido pelo Register em `Authorization: Bearer <token>`. Na criação, o Sales usa o e-mail assinado no JWT para iniciar a SAGA. O `sub` deve ser um UUID canônico em minúsculas. O Sales grava esse valor em `buyer_sub` para controlar a propriedade do pedido e usa o mesmo UUID como `buyerId` na SAGA.

A chave de idempotência aceita 1 a 128 caracteres ASCII visíveis. Ela é vinculada ao `sub` e ao hash do UUID normalizado da unidade. A repetição devolve o mesmo `201`, `Location` e snapshot inicial. Outra unidade com a mesma chave retorna `409`. Cancelamento e retirada usam o mesmo lock de linha para que apenas uma dessas operações vença a disputa.

## SAGA e migrations

- `000001_create_orders.sql` cria `orders` e `order_idempotency`.
- `000002_create_sales_messages.sql` cria `sales_inbox`, `sales_outbox` e o índice de publicação pendente.
- A fila `sales-command-queue` entrega `UpdateOrderStatus`, `CompleteOrder` e `CancelOrder` no envelope v1. O serviço confere o vínculo com o pedido, protege contra revisões antigas e confirma ao SQS após o commit.
- `orchestrator-command-queue` recebe `CreateOrderSaga`, `CancelOrderSaga`, `OrderPickedUp` e `SagaActionApplied` para `CompleteOrder` e `CancelOrder`. Pedido, inbox ou chave HTTP e outbox compartilham a transação. Um retry de publicação reutiliza o corpo e o `messageId` persistidos.
- `CompleteOrder` pode chegar antes de `UpdateOrderStatus`. Ele já inclui o preço e o ID de confirmação de estoque, que o Sales persiste. O orquestrador é responsável por atestar que o Inventory aplicou o `ConfirmSale` antes de publicar `CompleteOrder`.

## Desenvolvimento e testes

```powershell
docker compose up -d --wait postgres
mvn spring-boot:run
mvn -B test
mvn -B -Pintegration verify
```

O perfil `local` usa a API em `localhost:8082`, o PostgreSQL em `localhost:5434` e deixa o consumidor e o publicador SQS desativados. Para trocar o banco, defina `DB_URL`, `DB_USERNAME` e `DB_PASSWORD`. O OpenAPI está em `/v3/api-docs` e o Swagger UI em `/swagger-ui.html`.

Localmente, faça login no Register e use a mesma Variable `AUTH_LOCAL_JWT_SECRET` em ambos os serviços. Os testes usam chaves e mocks locais.

## Produção AWS

| Variável | Valor |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `prod` |
| `AWS_REGION` | Região das filas |
| `AUTH_ISSUER`, `AUTH_JWKS_URI` | Emissor e endereço interno do JWKS do Register. A audiência padrão é `ourcar-shop-api`. |
| `DB_HOST`, `DB_PASSWORD` | DNS do RDS e senha de Sales |
| `DB_PORT`, `DB_USERNAME` | Padrões `5432` e `sales_user` |
| `DB_SSL_ROOT_CERT` | Caminho do bundle CA do RDS montado no pod |
| `SALES_COMMAND_QUEUE_URL` | URL de `sales-command-queue` |
| `ORCHESTRATOR_COMMAND_QUEUE_URL` | URL de `orchestrator-command-queue` |

O perfil usa o banco `ourcar_shop_sales_db` com TLS `verify-full`. O SDK usa as credenciais temporárias da role IRSA vinculada à ServiceAccount. Na implantação, publique também `GET /api/v1/orders/{id}` na borda e no ingress para disponibilizar a consulta externamente.
