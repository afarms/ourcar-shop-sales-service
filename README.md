# ourcar-shop-sales-service

Cria pedidos para compradores cadastrados e controla consulta, desistência e retirada. O processamento da reserva e da compra ocorre pela SAGA assíncrona.

## Stack e persistência

* Java 21
* Spring Boot 3.5
* PostgreSQL
* Liquibase 
* SQS. 

Em `prod`, usa `ourcar_shop_sales_db` com TLS (Transport Layer Security) `verify-full` e SQS via IRSA. `orders` e `order_idempotency` persistem pedidos e replays HTTP. `sales_inbox` e `sales_outbox` persistem processamento e publicação.

## Endpoints e eventos

| Método ou fila | Acesso | Regra |
| --- | --- | --- |
| `POST /api/v1/orders` | `CUSTOMER` com e-mail no JWT | Corpo `{"vehicleUnitId":"<UUID>"}` e header `Idempotency-Key`. Retorna `201`, `Location` e pedido `PENDING`. |
| `GET /api/v1/orders/{id}` | Dono ou `ADMIN` | Estado atual. Pedido de outro comprador retorna `404`. |
| `POST /api/v1/orders/{id}/cancel` | Dono ou `ADMIN` | Registra a desistência e retorna `202`. Após retirada retorna `409`. |
| `PATCH /api/v1/orders/{id}/pickup` | `ADMIN` | Retorna `REMOVED` se o pedido está em `WAITING_PICKUP` e sem desistência registrada. |
| `sales-command-queue` | Consumo via IRSA | Recebe `UpdateOrderStatus`, `CompleteOrder` e `CancelOrder`. |
| `orchestrator-command-queue` | Publicação via IRSA | Envia `CreateOrderSaga`, `CancelOrderSaga`, `OrderPickedUp` e `SagaActionApplied` para conclusão ou cancelamento. |

## Ciclo do pedido e segurança

- O `sub` canônico em UUID do access token do Register é persistido em `buyer_sub` para autorização e idempotência. O mesmo UUID vai em `buyerId` nas mensagens. O e-mail vem da claim assinada do JWT e segue em `CreateOrderSaga` como `buyerEmail`. A Notification Lambda realiza o envio SMTP.
- `Idempotency-Key` aceita 1–128 caracteres ASCII visíveis. Mesma chave, comprador e unidade retornam o snapshot original. Outra unidade com a mesma chave retorna `409`.
- O pedido começa em `PENDING` e pode seguir para `RESERVED` e `WAITING_PICKUP`. O Orchestrator só libera conclusão após confirmar a venda no Inventory. `CompleteOrder` inclui o preço e o ID da confirmação de estoque, podendo chegar antes de `UpdateOrderStatus`.
- Cancelamento e retirada disputam o mesmo lock de linha. O pedido resulta em `CANCELED` após compensações ou `REMOVED` após retirada. O consumidor confirma após commit e a outbox preserva o mesmo ID em retry.

## Execução local e testes

Use JDK 21, Maven e Docker. API na porta `8082`, PostgreSQL local na `5434` e Swagger em `/swagger-ui.html`. O perfil `local` desativa SQS. Para autenticação local, use a mesma `AUTH_LOCAL_JWT_SECRET` do Register.

```powershell
docker compose up -d --wait postgres
mvn spring-boot:run
mvn -B test
mvn -B -Pintegration clean verify
```

Em `prod`, o manifesto injeta `AUTH_ISSUER`, `AUTH_JWKS_URI`, configuração do RDS e `SALES_COMMAND_QUEUE_URL` e `ORCHESTRATOR_COMMAND_QUEUE_URL`.

## JaCoCo e SonarQube Cloud

Com Java 21 e Docker, execute `mvn -B -Pintegration clean verify`. O JaCoCo combina os testes unitários e o `SalesIT` com PostgreSQL via Testcontainers. Abra `target/site/jacoco/index.html` para consultar a cobertura local. O scanner importa `target/site/jacoco/jacoco.xml` automaticamente.

1. No [projeto Sales](https://sonarcloud.io/dashboard?id=afarms_ourcar-shop-sales-service), abra **Administration → Analysis Method** e desative **Automatic Analysis** antes de ativar o scanner do CI.
2. No SonarQube Cloud, use **Access Tokens → Personal Tokens**. Gere um token com uma conta que possa executar análises no Sales.
3. Nos [segredos do GitHub Actions](https://github.com/afarms/ourcar-shop-sales-service/settings/secrets/actions), crie o segredo de repositório `SONAR_TOKEN`. O CI roda fora do ambiente `prod`.
4. Abra um PR interno para `main`. Confira no [CI](.github/workflows/ci.yml) a etapa do scanner, o resultado do Quality Gate e o artefato `jacoco-sales`. PRs de forks e do Dependabot executam somente os testes e a cobertura.
5. Após o merge, consulte **Measures → Coverage** no Sonar. Use **Overall Code** para o projeto e **New Code** para as alterações recentes.

## Publicação

Um push na `main` inicia o [CI/CD](.github/workflows/cd.yml). O job `verify` chama o CI para o commit integrado. Falha de teste, token ausente, reprovação do Quality Gate ou espera superior a 300 segundos pelo Sonar bloqueiam o job `publish`.

O CD monta a imagem na porta 8082 com o JAR validado da mesma execução. Se a tag imutável do commit já existir no ECR, reutiliza a imagem. O build local com `docker build .` continua compilando a partir do código-fonte.

Para analisar a `main` sem publicar, execute `ci.yml` manualmente. A execução manual de `cd.yml` sempre valida antes de publicar no ECR. Desmarque `deploy_to_eks` para pular a atualização do EKS.
