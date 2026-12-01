
# File Pulse

Plataforma backend para ingestão e processamento assíncrono de arquivos
CSV de alto volume, desenvolvida com **Java 25, Spring Boot 3.5 e Spring
Batch**.

O File Pulse monitora a chegada de arquivos no filesystem, valida sua
integridade, controla idempotência por conteúdo, processa registros em
chunks, persiste dados no PostgreSQL e mantém rastreabilidade do ciclo
de vida dos arquivos.

A arquitetura contempla controle transacional, concorrência, recuperação
após interrupções, reinício de processamentos, conciliação de cargas
lógicas e monitoramento de instâncias da aplicação.

------------------------------------------------------------------------

## 🎯 Objetivo

O objetivo do **File Pulse** é explorar decisões de engenharia aplicadas
ao processamento confiável de arquivos CSV com grande volume de
registros, sem carregar o arquivo inteiro em memória.

O projeto trabalha conceitos como:

- processamento em lote;
- chunk-oriented processing;
- idempotência;
- concorrência;
- controle transacional;
- tolerância a falhas;
- rastreabilidade;
- reconciliação de estado após interrupções;
- versionamento de schema;
- processamento parcial controlado;
- restart de processamentos;
- conciliação de cargas lógicas;
- identificação e monitoramento de instâncias.

O projeto possui finalidade educacional e demonstrativa, com foco na
aplicação de práticas de engenharia backend em cenários próximos aos
encontrados em sistemas corporativos.

------------------------------------------------------------------------

## 📌 Status atual

**MVP funcional validado — release em preparação**

O núcleo de ingestão, processamento, persistência, recuperação e
reinício está implementado.

A implementação da conciliação de cargas lógicas, o controle de
tentativas de processamento e o monitoramento de instâncias também
foram incorporados à arquitetura.

O escopo funcional do MVP encontra-se congelado (*feature freeze*).

A validação dos comportamentos críticos, os benchmarks representativos
e a containerização foram realizados. A etapa atual está concentrada
no versionamento, na validação da versão final e na publicação
da primeira release do projeto.

### Implementado

- Java NIO `WatchService`;
- validação de extensão, cabeçalho e metadados CSV;
- verificação de estabilidade do arquivo com retry configurável;
- movimentação entre diretórios de estado;
- proteção contra colisão de nomes;
- SHA-256 do arquivo completo e idempotência por conteúdo;
- proteção concorrente com restrições `UNIQUE` no PostgreSQL;
- Spring Batch com Reader, Processor e Writer;
- processamento transacional por chunks;
- skip de registros inválidos;
- auditoria dos registros ignorados;
- `JdbcBatchItemWriter`;
- PostgreSQL e Flyway;
- rastreabilidade entre registros, arquivos e cargas lógicas;
- controle do ciclo de vida em `file_processing`;
- auditoria de rejeições em `file_rejection`;
- rastreabilidade do caminho físico final;
- restart de processamentos com falha;
- preservação de chunks confirmados;
- recuperação de processamentos abandonados;
- detecção de arquivos órfãos;
- reconciliação entre estado persistido e filesystem;
- suporte a arquivos `ORIGINAL` e `COMPLEMENTAR`;
- identificação de registros por `id_registro`;
- unicidade de registros por carga lógica;
- implementação da conciliação de cargas lógicas;
- bloqueio pessimista de cargas lógicas;
- controle de reservas de processamento;
- identificação de tentativas de execução;
- validação da integridade do reinício;
- identificação de instâncias por UUID;
- monitoramento de instâncias por heartbeat;
- controle de autorização operacional;
- operações compensatórias durante falhas de preparação do restart;
- API REST de consulta de processamentos com paginação;
- testes unitários;
- infraestrutura de testes de integração com Testcontainers;
- conciliação automática da carga lógica validada por teste de regressão;
- validação integrada de concorrência e reinício;
- benchmarks com até 1.000.000 de registros;
- containerização com Docker e build multi-stage;
- execução com usuário não privilegiado;
- ambiente reproduzível com Docker Compose;
- configuração de credenciais por variáveis de ambiente;
- volumes persistentes para PostgreSQL e arquivos;
- validação funcional e de persistência após recriação dos containers.

### Em finalização

- versionamento e validação da versão final;
- publicação da release do MVP.

### Evoluções futuras

As funcionalidades abaixo não fazem parte do escopo de conclusão
do MVP:

- ampliação da API REST de acompanhamento;
- Spring WebFlux;
- Server-Sent Events (SSE);
- dashboard;
- métricas avançadas com Micrometer, Prometheus e Grafana;
- OpenAPI / Swagger;
- mensageria;
- processamento distribuído;
- múltiplos workers;
- orquestração de containers.

------------------------------------------------------------------------

## 🛠️ Stack tecnológica

| Tecnologia | Papel | Estado |
| --- | --- | --- |
| Java 25 | Linguagem principal | ✅ |
| Spring Boot 3.5.16 | Framework | ✅ |
| Spring Batch 5.x | Processamento em lote | ✅ |
| Java NIO `WatchService` | Monitoramento do filesystem | ✅ |
| PostgreSQL | Persistência | ✅ |
| Spring JDBC | Acesso ao banco de dados | ✅ |
| JDBC Batch | Escrita otimizada | ✅ |
| Flyway | Versionamento do schema | ✅ |
| Maven | Build e dependências | ✅ |
| JUnit / Mockito | Testes unitários | ✅ |
| Testcontainers | Testes de integração | ✅ |
| Spring Boot Actuator | Dependência presente | ✅ |
| Docker | Containerização da aplicação | ✅ |
| Docker Compose | Ambiente de execução reproduzível | ✅ |

O projeto também possui dependências de Spring Web e Spring Data JPA,
mas o Writer de ingestão utiliza JDBC Batch.

------------------------------------------------------------------------

## 🏗️ Arquitetura atual

```text
CSV
 │
 ▼
/entrada
 │
 ▼
Java NIO WatchService
 │
 ▼
FileEventHandler
 │
 ├── validação de formato e cabeçalho
 ├── estabilidade + retry
 └── SHA-256
        │
        ▼
   Idempotência
    /       \
duplicado    novo
   │          │
   ▼          ▼
/rejeitados  /processamento
   │          │
   ▼          ▼
auditoria   LeitorMetadadosArquivoCsv
              │
              ▼
        CargaLogicaService
         /           \
    ORIGINAL      COMPLEMENTAR
       │               │
   cria carga      bloqueia carga
       │           valida carga
       └──────┬────────┘
              ▼
       Reserva de processamento
              │
              ▼
       file_processing
              │
              ▼
          Spring Batch
     Reader → Processor → Writer
              │
              ▼
          PostgreSQL
       customer + logical_load
              │
         /          \
      sucesso       falha
         │            │
         ▼            ▼
 /processados       /erro
         │            │
         └─────┬──────┘
               ▼
       Atualização de estado
               │
               ▼
       Conciliação da carga
```

A carga lógica agrupa registros provenientes de um ou mais arquivos
físicos.

A conclusão de cada arquivo não implica, por si só, a conclusão
da carga lógica.

O controle operacional também considera a identidade da instância
responsável e a tentativa ativa de processamento.

------------------------------------------------------------------------

## 📂 Ciclo de vida dos arquivos

```text
./files/
├── entrada/
├── processamento/
├── processados/
├── erro/
└── rejeitados/
```

- `/entrada`: ponto monitorado pelo `WatchService`.
- `/processamento`: arquivos aceitos para processamento.
- `/processados`: arquivos finalizados pelo fluxo Batch.
- `/erro`: falhas, abandonos e recuperações operacionais.
- `/rejeitados`: arquivos recusados antes do processamento normal.

Configuração atual:

```yaml
fileprocessor:
  directory:
    diretorio-entrada: ./files/entrada
    diretorio-processamento: ./files/processamento
    diretorio-processados: ./files/processados
    diretorio-erro: ./files/erro
    diretorio-rejeitados: ./files/rejeitados

  stability:
    verificacoes-estabilidade: 3
    maximo-tentativas: 10
    intervalo-verificacao-ms: 1000
    maximo-retentativas: 3
    intervalo-retentativa-ms: 5000

  recovery:
    abandoned-after-minutes: 30
```

------------------------------------------------------------------------

## 🔄 Fluxo atual

```text
1. WatchService detecta ENTRY_CREATE
        ↓
2. FileEventHandler recebe o Path
        ↓
3. Validação de formato e estabilidade + retry
        ↓
4. SHA-256 do arquivo completo
        ↓
5. Verificação de idempotência
   ├── duplicado → /rejeitados + auditoria
   └── novo
        ↓
6. Movimentação para /processamento
        ↓
7. Leitura e validação de metadados CSV
        ↓
8. Preparação da carga lógica
   ├── ORIGINAL → cria carga INCOMPLETA
   └── COMPLEMENTAR → bloqueia e valida carga existente
        ↓
9. Reserva de processamento
        ↓
10. Identificação da tentativa e da instância
        ↓
11. Spring Batch: Reader → Processor → Writer
        ↓
12. Persistência por chunks com vínculos de origem
        ↓
13. Finalização do processamento
        ↓
14. Atualização de estado e caminho final
        ↓
15. Conciliação da carga lógica
```

A restrição `UNIQUE` sobre o hash protege a identidade física do
arquivo.

A unicidade de `(logical_load_id, record_identifier)` protege a
identidade de cada registro dentro da carga lógica.

------------------------------------------------------------------------

## 📄 Formato do CSV

O CSV utiliza UTF-8, separador `|`, três linhas de metadados e um
cabeçalho obrigatório antes dos registros.

```text
idCarga|CAIXA-20261112-000001
tipoArquivo|ORIGINAL
totalRegistros|3
id_registro|nome|cpf|agencia|conta|valor|mes_referencia
REG-000001|Cliente 1|52998224725|0001|000001|100.00|10/26
REG-000002|Cliente 2|52998224725|0001|000002|150.00|10/26
REG-000003|Cliente 3|52998224725|0001|000003|200.00|10/26
```

Regras verificadas:

- `idCarga`: padrão `CAIXA-AAAAMMDD-NNNNNN`;
- `tipoArquivo`: `ORIGINAL` ou `COMPLEMENTAR`;
- `totalRegistros`: inteiro maior que zero;
- cabeçalho exatamente igual ao formato esperado;
- `id_registro`: formato `REG-` seguido de pelo menos seis dígitos.

`totalRegistros` representa o total esperado da **carga lógica**,
e não necessariamente a quantidade de linhas de cada arquivo físico.

O Reader ignora as quatro primeiras linhas, correspondentes aos
metadados e ao cabeçalho.

O Processor valida e converte os dados e associa cada registro ao
arquivo físico e à carga lógica.

------------------------------------------------------------------------

## 🧷 Cargas lógicas e arquivos complementares

Uma carga lógica identifica um conjunto de registros que pode ser
entregue em mais de um arquivo físico.

```text
logical_load (idCarga)
       │
       ├── file_processing ORIGINAL
       │        └── customer REG-000001 ...
       │
       ├── file_processing COMPLEMENTAR
       │        └── customer REG-000002 ...
       │
       └── file_processing COMPLEMENTAR
                └── customer REG-000003 ...
```

### Arquivo ORIGINAL

- Deve informar um `idCarga` ainda não utilizado.
- Cria a carga em `logical_load` com status `INCOMPLETA`.
- Registra o total esperado de registros.
- Vincula o processamento físico à carga criada.

### Arquivo COMPLEMENTAR

- Deve informar um `idCarga` já existente.
- A carga precisa estar em `INCOMPLETA`.
- O `totalRegistros` deve ser igual ao da carga original.
- A carga é bloqueada durante a reserva do processamento.
- O arquivo possui seu próprio `file_processing`, mas compartilha a
  mesma `logical_load`.

### Unicidade por carga

A combinação abaixo possui proteção de unicidade no PostgreSQL:

```sql
(logical_load_id, record_identifier)
```

Assim, o mesmo `id_registro` não pode ser persistido duas vezes na
mesma carga lógica.

### Conciliação da carga lógica

```text
logical_load (INCOMPLETA)
          │
          ├── ORIGINAL
          └── COMPLEMENTAR
                   │
                   ▼
        registros persistidos
                   │
                   ▼
       comparar com expected_records
                   │
                   ▼
       verificar processamentos ativos
                   │
          /----------------\
 critérios pendentes     critérios atendidos
         │                  │
         ▼                  ▼
    INCOMPLETA           CONCLUIDA
```

A conciliação utiliza a quantidade de registros efetivamente
persistidos no PostgreSQL.

A conclusão depende dos seguintes critérios:

- carga com status `INCOMPLETA`;
- quantidade de registros igual ao total esperado;
- ausência de processamentos associados com status `PROCESSANDO`.

A operação utiliza bloqueio pessimista e atualização condicional
do estado.

Uma carga concluída não pode receber novos arquivos complementares
nem permitir novas reservas de reinício.

O ciclo completo de conciliação foi validado com arquivo ORIGINAL,
arquivo COMPLEMENTAR e conclusão automática da carga, incluindo
teste de regressão com PostgreSQL.

------------------------------------------------------------------------

## 👀 Monitoramento com Java NIO

O `DirectoryWatcher` utiliza `WatchService` para detectar eventos do
filesystem.

```text
WatchService.take()
       ↓
WatchKey
       ↓
pollEvents()
       ↓
ENTRY_CREATE
       ↓
Path
       ↓
FileEventHandler
```

O watcher detecta; regras de validação, hash, idempotência, Batch e
movimentação permanecem em componentes próprios.

------------------------------------------------------------------------

## 🧪 Estabilidade do arquivo

`ENTRY_CREATE` não garante que o produtor terminou de gravar o arquivo.

```text
arquivo detectado
      ↓
verificações sucessivas
   ├── continua mudando → aguarda/retry
   └── permanece estável → prossegue
```

Se o arquivo não estabilizar dentro da política configurada, ele é
rejeitado e auditado.

------------------------------------------------------------------------

## 🔐 Idempotência por SHA-256

A identidade técnica do arquivo é baseada no conteúdo, não no nome.

```text
arquivo estável
     ↓
SHA-256
     ↓
consulta file_processing
   /             \
existe          não existe
  ↓                ↓
duplicado       prossegue
```

A estratégia possui duas barreiras:

1. **Pre-check na aplicação**, para interromper cedo o fluxo.
2. **`UNIQUE(file_hash)` no PostgreSQL**, para proteger contra
   concorrência.

A aplicação trata violações de unicidade durante a reserva do
processamento.

A integridade não depende exclusivamente de verificações realizadas
na aplicação.

------------------------------------------------------------------------

## ⚙️ Spring Batch

```text
FlatFileItemReader
        ↓
ClienteItemProcessor
        ↓
JdbcBatchItemWriter
        ↓
PostgreSQL
```

O Reader lê progressivamente os registros após as quatro linhas
iniciais.

O Processor valida e transforma os dados, preenchendo:

- `file_processing_id`;
- `logical_load_id`;
- `record_identifier`.

O Writer executa inserts em lote na tabela `customer`.

Registros inválidos podem ser ignorados pela configuração fault
tolerant do Step e auditados para posterior análise.

------------------------------------------------------------------------

## 📦 Chunk-oriented processing

O processamento ocorre em unidades transacionais menores:

```text
chunk 1 → processa → grava → COMMIT
chunk 2 → processa → grava → COMMIT
chunk 3 → processa → grava → COMMIT
...
```

Isso limita o consumo de memória e o tamanho das transações.

A estratégia também permite preservar o progresso confirmado
durante falhas de processamento.

O tamanho ideal do chunk deve ser avaliado por benchmark, não
por suposição.

------------------------------------------------------------------------

## 🧭 Processamento parcial controlado

A estratégia adotada é **processamento parcial controlado**.

```text
chunk 1 → COMMIT
chunk 2 → COMMIT
chunk 3 → COMMIT
chunk 4 → falha / ROLLBACK
```

Os chunks anteriores permanecem persistidos.

O projeto não pretende substituir esse comportamento por uma
única transação para o arquivo inteiro.

A rastreabilidade de origem está representada por:

```text
logical_load
    │ 1:N
    ▼
file_processing
    │ 1:N
    ▼
  customer
```

Cada registro mantém a identificação do processamento de origem
e da carga lógica correspondente.

------------------------------------------------------------------------

## 🔁 Restart de processamento com falha

O `JobService.reiniciar(idProcessamentoArquivo)` aceita processamentos
com status `FALHOU` e caminho de arquivo recuperável.

```text
processamento FALHOU
         │
         ▼
validar autorização da instância
         │
         ▼
validar processamento e arquivo
         │
         ▼
identificar carga lógica
         │
         ▼
bloquear carga
         │
         ▼
validar estado e vínculo da carga
         │
         ▼
reservar nova tentativa
      /       \
 recusada     aceita
    │            │
    ▼            ▼
 rejeitar    mover arquivo
                 │
                 ▼
       atualizar caminho ativo
                 │
                 ▼
          reiniciar Job
                 │
                 ▼
       retomar estado persistido
```

A reserva de reinício verifica:

- existência da carga lógica;
- status da carga;
- vínculo entre processamento e carga;
- disponibilidade da reserva;
- identificação da tentativa;
- identificação da instância responsável.

O Spring Batch utiliza o estado persistido para retomar o
processamento, preservando os chunks já confirmados.

### Identidade do Job

O identificador do processamento físico é utilizado como parâmetro
identificador do Job.

Os demais parâmetros operacionais não alteram a identidade da
instância do Job:

```text
fileProcessingId → identificador

filePath         → não identificador
logicalLoadId    → não identificador
attemptId        → não identificador
```

Isso permite diferenciar tentativas operacionais sem criar uma
nova identidade de processamento a cada reinício.

### Compensação de falhas

Falhas durante a preparação ou inicialização conhecida do Job
podem acionar operações compensatórias.

```text
reserva realizada
        │
        ▼
movimentação do arquivo
        │
        X falha
        │
        ▼
compensação
        │
        ├── devolver arquivo para /erro
        └── cancelar reserva da tentativa
```

Quando o estado real da execução é incerto, o fluxo evita
movimentações automáticas que possam comprometer a integridade
do processamento.

------------------------------------------------------------------------

## 🚨 Tolerância a falhas por registro

```text
Reader
  ↓
Processor
  ├── válido ─────────► Writer
  └── inválido
         ↓
      exceção
         ↓
        skip
         ↓
 auditoria do registro
```

Enquanto o limite configurado de skips não for ultrapassado, o job
pode continuar.

Se o limite for excedido, o processamento falha e o arquivo segue
para `/erro`.

Ao concluir com registros ignorados, o arquivo pode receber status
`COMPLETO_COM_FALHAS`.

A auditoria permite localizar os registros problemáticos, inclusive
após restart.

------------------------------------------------------------------------

## 🔒 Controle de concorrência

O File Pulse utiliza mecanismos complementares para proteger
operações concorrentes.

| Mecanismo | Finalidade |
| --- | --- |
| `UNIQUE` | Impedir duplicidades no banco |
| `@Transactional` | Delimitar operações transacionais |
| `SELECT FOR UPDATE` | Bloquear operações críticas da carga |
| Updates condicionais | Proteger transições de estado |
| `active_attempt_id` | Identificar a tentativa ativa |
| `instance_id` | Identificar a instância responsável |
| Controle local de execução | Registrar tentativas em preparação ou execução |

O bloqueio pessimista da carga lógica é utilizado durante:

- reserva de processamento complementar;
- conciliação da carga;
- reserva de tentativa de reinício.

```text
transação
    │
    ▼
SELECT FOR UPDATE
    │
    ▼
validar estado da carga
    │
    ▼
executar operação
    │
    ▼
COMMIT / ROLLBACK
```

O bloqueio permite serializar operações críticas sobre uma mesma
carga lógica.

Os cenários concorrentes essenciais de reserva, conciliação e
reinício foram validados por testes de integração.

------------------------------------------------------------------------

## 🖥️ Identidade e monitoramento de instâncias

Cada instância do File Pulse recebe um identificador UUID durante
sua execução.

```text
inicialização da aplicação
          │
          ▼
IdentidadeInstanciaService
          │
          ▼
      UUID da instância
          │
          ▼
MonitoramentoInstanciaService
          │
          ▼
registro no PostgreSQL
          │
          ▼
instância autorizada
```

O monitoramento utiliza heartbeat periódico.

```text
instância autorizada
          │
          ▼
atualizar heartbeat
          │
     /---------\
  sucesso      falha
     │           │
     ▼           ▼
  mantém       perde
autorização  autorização
                 │
                 ▼
         bloqueia novos Jobs
```

A implementação atual utiliza atualização do heartbeat a cada
dez segundos.

Caso a autorização seja perdida ou não possa ser confirmada,
a instância deixa de estar autorizada a iniciar novos
processamentos.

O encerramento da aplicação também é registrado quando possível.

### Controle local de tentativas

O `ControleExecucaoJobService` mantém o controle das tentativas
operacionais em memória.

```text
PREPARANDO
     │
     ▼
EXECUTANDO
     │
     ▼
finalização da tentativa
```

O controle local complementa as informações persistidas no
PostgreSQL.

Esses mecanismos contribuem para a confiabilidade operacional,
mas não representam uma arquitetura distribuída horizontalmente
validada.

------------------------------------------------------------------------

## 💾 PostgreSQL

### `logical_load`

Agrupa os arquivos de uma mesma carga de negócio.

```text
id
load_identifier
expected_records
status
created_at
completed_at
```

Estados:

```text
INCOMPLETA
CONCLUIDA
```

A carga é criada como `INCOMPLETA`.

A implementação da conciliação permite atualizar o status para
`CONCLUIDA` quando os critérios de conclusão são atendidos.

### `file_processing`

Controla identidade, estado e rastreabilidade do arquivo físico.

Principais informações:

```text
id
file_name
file_path
final_file_path
file_hash
logical_load_id
file_type
status
read_count
write_count
skip_count
started_at
finished_at
error_message
active_attempt_id
instance_id
```

Estados de domínio relevantes:

```text
PROCESSANDO
COMPLETO
COMPLETO_COM_FALHAS
FALHOU
ABANDONADO
```

O tipo de arquivo é `ORIGINAL` ou `COMPLEMENTAR`.

### `customer`

Armazena os registros válidos, incluindo a origem física e lógica.

```text
file_processing_id
logical_load_id
record_identifier
name
cpf
agency
account
value
reference_month
```

O índice único `(logical_load_id, record_identifier)` impede
identificadores repetidos dentro da mesma carga.

### `file_processing_error`

Mantém a auditoria dos registros ignorados, incluindo informações
necessárias para localizar o erro no arquivo.

### `file_rejection`

Registra rejeições e recuperações que não representam uma execução
normal do Batch.

```text
file_name
file_path
file_hash
reason
details
rejected_at
```

Motivos incluem:

```text
INVALID_FORMAT
INVALID_HEADER
UNSTABLE_FILE
DUPLICATE
ORPHAN_PROCESSING_FILE
ORPHAN_DUPLICATE
```

### Controle de instâncias

Mantém informações relacionadas à identificação, registro,
heartbeat e encerramento das instâncias do File Pulse.

### Metadados do Spring Batch

As tabelas `BATCH_*` armazenam informações relacionadas às
instâncias, execuções, parâmetros e contextos dos Jobs e Steps.

Essas informações são utilizadas pelo Spring Batch durante
o controle de execução e restart.

------------------------------------------------------------------------

## 🗃️ Flyway

O schema de negócio é versionado com **Flyway**.

```text
código da aplicação
        +
migrations versionadas
        =
schema reproduzível
```

As migrations ficam em:

```text
src/main/resources/db/migration/
```

O versionamento contempla estruturas relacionadas ao processamento,
rejeições, auditoria, cargas lógicas, unicidade de registros,
tentativas e controle de instâncias.

A configuração validada para o MVP é:

```yaml
spring:
  jpa:
    open-in-view: false
    hibernate:
      ddl-auto: validate
  batch:
    jdbc:
      initialize-schema: always
    job:
      enabled: false
  flyway:
    enabled: true
    baseline-on-migrate: false
```

O Flyway gerencia o schema de negócio (V1 a V13), enquanto o Hibernate
valida o mapeamento sem alterar o schema. O Spring Batch inicializa suas
próprias tabelas de metadados. O baseline automático permanece desabilitado
para evitar adoção silenciosa de schemas preexistentes não versionados.
A configuração foi validada em banco vazio e banco existente via Docker Compose.

------------------------------------------------------------------------

## 🚚 Movimentação e colisão de nomes

O `MovimentacaoArquivoService` centraliza movimentações com Java NIO
`Files.move(...)`.

O File Pulse não sobrescreve silenciosamente um arquivo já existente.

Em colisões, utiliza nome alternativo com UUID:

```text
destino/arquivo.csv
       já existe
           ↓
destino/arquivo_<uuid>.csv
```

O caminho efetivamente utilizado pode ser persistido em
`final_file_path`.

------------------------------------------------------------------------

## 🧾 Rastreabilidade do caminho final

`file_path` representa o caminho do arquivo associado ao
processamento.

`final_file_path` representa o destino físico efetivo:

```text
file_path
./files/processamento/clientes.csv

final_file_path
./files/processados/clientes.csv
```

Em colisões, `final_file_path` registra o nome real gerado.

Durante o restart, o caminho associado à tentativa ativa também
é atualizado.

------------------------------------------------------------------------

## 🛡️ Recuperação após interrupções

Filesystem e PostgreSQL não participam da mesma transação distribuída.

Por isso, o File Pulse utiliza mecanismos de recuperação e
reconciliação operacional.

```text
ApplicationReadyEvent
        ↓
FileProcessingRecoveryService
        ↓
reconciliação de estados
```

### Processamentos abandonados

Processamentos que permanecem ativos após interrupções são
avaliados conforme os critérios de recuperação implementados.

```text
processamento potencialmente abandonado
       ↓
avaliar estado operacional
       ↓
verificar arquivo associado
       ↓
aplicar política de recuperação
```

A política é conservadora: **não reprocessar automaticamente
arquivos que possam possuir chunks previamente confirmados**.

### Reconciliação de `/processamento`

```text
arquivo em /processamento
        ↓
consultar estado persistido
     /        \
 encontrado   ausente
     ↓           ↓
  status        SHA-256
     ↓           ↓
reconciliar    avaliar órfão
```

A reconciliação preserva o histórico e busca corrigir divergências
entre o estado persistido e a localização física do arquivo.

------------------------------------------------------------------------

## 🧩 Arquivos órfãos

Uma interrupção pode ocorrer depois da movimentação física e antes
da criação do registro:

```text
moveToProcessing()
        ↓
arquivo em /processamento
        X aplicação encerra
        ↓
sem file_processing correspondente
```

O SHA-256 diferencia:

```text
órfão
  ↓
SHA-256
 /     \
hash    hash
existe  não existe
  ↓          ↓
ORPHAN_    ORPHAN_
DUPLICATE  PROCESSING_FILE
```

O arquivo é encaminhado ao fluxo de recuperação e a ocorrência
é auditada em `file_rejection`.

------------------------------------------------------------------------

## ⚖️ Consistência entre filesystem e banco

O projeto trabalha com recursos independentes:

```text
filesystem + PostgreSQL
```

Uma movimentação de arquivo e um `INSERT` ou `UPDATE` não formam
uma única transação ACID.

Por isso, a arquitetura utiliza:

- operações defensivas;
- idempotência;
- restrições de banco;
- controle transacional;
- identificação de tentativas;
- rastreabilidade de caminhos;
- auditoria;
- operações compensatórias;
- reconciliação após interrupções.

O objetivo é tornar inconsistências possíveis detectáveis e
recuperáveis, sem assumir atomicidade entre recursos independentes.

------------------------------------------------------------------------

## 🧠 Decisões arquiteturais

| Decisão | Motivo |
| --- | --- |
| `WatchService` | Detectar eventos sem polling contínuo |
| Verificação de estabilidade | `ENTRY_CREATE` não garante gravação concluída |
| SHA-256 completo | Identidade baseada no conteúdo |
| Pre-check + `UNIQUE(file_hash)` | Fluxo controlado e proteção concorrente |
| Spring Batch | Processamento em lote |
| Chunks | Limitar memória e transações |
| JDBC Batch | Reduzir round-trips ao PostgreSQL |
| Flyway | Versionar e reproduzir o schema |
| Diretórios por estado | Explicitar ciclo físico |
| `final_file_path` | Registrar destino efetivo |
| UUID em colisões | Evitar sobrescrita silenciosa |
| Recovery | Reconciliar filesystem e banco |
| Carga lógica | Separar processamento físico de conclusão de negócio |
| Unicidade por carga | Impedir duplicidade de registros |
| Bloqueio pessimista | Proteger operações críticas |
| Updates condicionais | Proteger transições de estado |
| Identidade estável do Job | Permitir restart com estado persistido |
| Identificação de tentativas | Controlar execuções operacionais |
| Identificação de instâncias | Identificar responsabilidade pelo processamento |
| Heartbeat | Monitorar autorização operacional |
| Compensação | Tratar falhas entre recursos independentes |
| Processamento parcial controlado | Preservar o modelo transacional por chunks |
| Docker multi-stage | Separar build e runtime |
| Usuário não privilegiado | Reduzir privilégios da aplicação |
| Volumes nomeados | Preservar dados e arquivos após recriação |

------------------------------------------------------------------------

## 🧪 Testes automatizados

O projeto utiliza testes unitários e infraestrutura de testes
de integração com PostgreSQL e Testcontainers.

### Testes unitários

Os cenários contemplam comportamentos relacionados a:

- validação de arquivos e metadados;
- preparação de cargas originais;
- preparação de cargas complementares;
- rejeição de cargas inexistentes;
- rejeição de cargas concluídas;
- divergência do total esperado de registros;
- reserva de processamento;
- conciliação de cargas;
- reserva de tentativa de reinício;
- vínculo entre processamento e carga lógica;
- ordem de execução de operações críticas;
- tratamento de reservas recusadas.

### Testes de integração

Os cenários documentados incluem:

- processamento com PostgreSQL;
- persistência por chunks;
- falhas controladas;
- persistência parcial;
- rollback;
- restart;
- preservação de registros confirmados;
- auditoria de registros ignorados.

### Validação final do MVP

A suíte completa foi executada com `mvn clean verify` em 01/12/2026:

```text
Tests run: 153, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

A revisão funcional identificou 21 classes de testes e cenários de:

- conciliação ORIGINAL / COMPLEMENTAR / CONCLUIDA;
- concorrência entre conciliação e reserva de reinício, nas duas ordens;
- fencing transacional e rejeição de tentativas ou instâncias inválidas;
- rollback e preservação de chunks confirmados;
- recuperação de abandonos e auditoria de órfãos;
- restart e registros ignorados;
- consultas REST, paginação e migrations em PostgreSQL real via Testcontainers.

A revisão considera os cenários declarados e os resultados executados;
não equivale a uma medição de cobertura de linhas ou branches por JaCoCo.

------------------------------------------------------------------------

## 📈 Benchmark de performance

O File Pulse foi projetado para processar arquivos de grande
volume utilizando leitura incremental e processamento em chunks.

Foram executados três benchmarks locais em 01/12/2026, sequencialmente
na mesma JVM, com PostgreSQL local e processamento por chunks de 10 registros.

### Ambiente de execução

| Componente | Especificação |
| --- | --- |
| Sistema operacional | Ubuntu 26.04.1 LTS |
| Kernel | Linux 7.0.0-44-generic |
| CPU | Intel Core i7-10510U, 4 núcleos / 8 threads, 1,80–4,90 GHz |
| Arquitetura | x86_64 |
| RAM reconhecida | 14 GiB |
| Armazenamento disponível | Crucial BX500 SATA 1 TB e ADATA NVMe 256 GB |
| Java | OpenJDK 25.0.5.1 |
| Maven | 3.9.14 |
| Spring Boot | 3.5.16 |
| PostgreSQL | 16.13 |

### Resultados

| Métrica | B01 | B02 | B03 |
| --- | ---: | ---: | ---: |
| Registros | 10.000 | 100.000 | 1.000.000 |
| Tempo do Step (s) | 3,637 | 18,525 | 177,974 |
| Tempo do Job (s) | 3,666 | 18,541 | 177,984 |
| Tempo ponta a ponta (s) | 7,782 | 23,624 | 183,277 |
| Throughput do Job (reg/s) | 2.728 | 5.393 | 5.618 |
| Registros persistidos | 10.000 | 100.000 | 1.000.000 |
| Registros ignorados | 0 | 0 | 0 |
| Carga lógica | CONCLUIDA | CONCLUIDA | CONCLUIDA |

O throughput é calculado dividindo os registros pelo tempo do Job.
O tempo ponta a ponta inclui a detecção pelo watcher, a verificação de
estabilidade e o processamento até a conclusão do Job.

Foram persistidos 1.110.000 registros em 200,191 segundos acumulados de
Jobs. A conferência no PostgreSQL confirmou a quantidade esperada e
persistida, sem pendências, nos três cenários.

### Análise e limitações

Entre B02 e B03, o volume aumentou 10 vezes e o tempo do Job aumentou
aproximadamente 9,60 vezes, indicando comportamento próximo da
linearidade nesse intervalo. O throughput observado cresceu cerca de 4,2%.

- Uma execução por cenário, na mesma JVM; aquecimento e caches podem influenciar os resultados.
- CPU, memória e I/O não foram monitorados durante os benchmarks.
- Não foi confirmado qual dispositivo físico armazenava os arquivos e o banco.
- Não houve teste de saturação, repetição estatística ou comparação entre tamanhos de chunk.
- Os resultados caracterizam o ambiente avaliado, não a capacidade máxima da aplicação.

------------------------------------------------------------------------

## ▶️ Execução local e testes

Pré-requisitos:

- JDK 25;
- Maven;
- PostgreSQL;
- Docker para os testes de integração com Testcontainers.

### Clonar o repositório

```bash
git clone https://github.com/jardsguimaraes/FilePulse.git
cd FilePulse
```

### Configuração do PostgreSQL

O `application.yaml` aponta para o banco:

```text
jdbc:postgresql://localhost:5432/filepulse
```

As credenciais são fornecidas por variáveis de ambiente:

```bash
export POSTGRES_USERNAME="seu_usuario"
export POSTGRES_PASSWORD="sua_senha"
```

### Executar os testes

```bash
mvn clean test
```

Para executar o ciclo de verificação do Maven:

```bash
mvn clean verify
```

Para executar individualmente os cenários de restart documentados:

```bash
mvn -Dtest=FileProcessingRestartIntegrationTest test
mvn -Dtest=RegistroIgnoradoRestartIntegrationTest test
```

### Executar a aplicação

```bash
mvn spring-boot:run
```

Os jobs não são disparados automaticamente no startup:

```yaml
spring:
  batch:
    job:
      enabled: false
```

A ingestão é iniciada pelo fluxo de monitoramento de arquivos.

### Processar um arquivo

```text
1. Inicializar a aplicação
        ↓
2. Preparar um CSV válido
        ↓
3. Disponibilizar em /entrada
        ↓
4. Acompanhar os logs
        ↓
5. Verificar o diretório de destino
        ↓
6. Consultar os registros no PostgreSQL
```

------------------------------------------------------------------------

## 🐳 Execução com Docker Compose

O File Pulse disponibiliza um ambiente reproduzível com Docker Compose,
sem necessidade de instalar Java, Maven ou PostgreSQL no host.

### Pré-requisitos

- Docker;
- Docker Compose.

### Clonar o repositório e configurar o ambiente

```bash
git clone https://github.com/jardsguimaraes/FilePulse.git
cd FilePulse
cp .env.example .env
```

Edite o arquivo `.env` antes de iniciar os containers:

```dotenv
POSTGRES_USERNAME=filepulse
POSTGRES_PASSWORD=change_me
```

Substitua a senha de exemplo por uma senha própria. O usuário também
pode ser personalizado. O arquivo `.env` não é versionado; somente
`.env.example` é disponibilizado como modelo.

Variáveis previamente exportadas no terminal podem ter precedência
sobre os valores do `.env`. As credenciais do PostgreSQL são utilizadas
na inicialização de um volume de dados vazio; alterar o `.env` depois
não altera automaticamente os usuários e senhas de um banco existente.

### Inicializar o ambiente

```bash
docker compose up -d --build
```

O Compose aguarda o PostgreSQL ficar saudável antes de iniciar a
aplicação. O Flyway aplica as migrations necessárias durante o startup.

```bash
docker compose ps
curl http://localhost:8081/actuator/health
```

Aguarde a inicialização da aplicação antes de consultar o Actuator.
Resultado esperado:

```json
{"status":"UP"}
```

### Arquitetura do ambiente

```text
Docker Compose
    │
    ├── File Pulse (localhost:8081 → 8080)
    │     ├── Java 25 / Spring Boot / Spring Batch
    │     └── filepulse-files → /app/files
    │
    └── PostgreSQL 16 (rede interna)
          └── postgres-data → /var/lib/postgresql/data
```

A imagem utiliza build multi-stage e executa a aplicação com usuário
não privilegiado. A porta do PostgreSQL não é publicada no host.
Os volumes nomeados preservam os dados e os arquivos independentemente
do ciclo de vida dos containers.

### Processar um arquivo CSV

Crie um arquivo de exemplo na raiz do repositório:

```bash
cat > /tmp/clientes.csv <<'CSV'
idCarga|CAIXA-20261201-888001
tipoArquivo|ORIGINAL
totalRegistros|3
id_registro|nome|cpf|agencia|conta|valor|mes_referencia
REG-000001|Cliente Docker A|52998224725|0001|000001|100.00|11/26
REG-000002|Cliente Docker B|11144477735|0001|000002|200.00|11/26
REG-000003|Cliente Docker C|12345678909|0001|000003|300.00|11/26
CSV
```

Utilize um `idCarga` ainda não cadastrado para cada nova carga ORIGINAL.
Com a aplicação inicializada, copie o arquivo para o container:

```bash
docker compose cp /tmp/clientes.csv filepulse:/tmp/clientes.csv
docker compose exec filepulse sh -c '
cp /tmp/clientes.csv /app/files/clientes.csv &&
mv /app/files/clientes.csv /app/files/entrada/
'
```

A cópia é concluída fora do diretório monitorado antes da movimentação
para `/entrada`. Os arquivos são armazenados no volume do container,
não no diretório `./files` do host.

### Acompanhar o processamento

```bash
docker compose logs -f filepulse
```

Utilize `Ctrl+C` para sair do acompanhamento sem parar os containers.

```bash
docker compose exec filepulse ls -lh /app/files/processados/
```

### Consultar o PostgreSQL

Para abrir o terminal interativo do banco:

```bash
docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
```

Para verificar a carga do exemplo diretamente pelo terminal:

```bash
docker compose exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"' <<'SQL'
SELECT
    l.id,
    l.load_identifier,
    l.expected_records,
    COUNT(c.logical_load_id) AS registros_persistidos,
    l.expected_records - COUNT(c.logical_load_id) AS pendentes,
    l.status
FROM logical_load l
LEFT JOIN customer c ON c.logical_load_id = l.id
WHERE l.load_identifier = 'CAIXA-20261201-888001'
GROUP BY l.id;
SQL
```

Resultado esperado em um ambiente novo: três registros esperados,
três persistidos, zero pendências e status `CONCLUIDA`.
A opção `-T` desabilita a alocação de TTY para a consulta via heredoc.

### Encerrar e recriar o ambiente

```bash
docker compose down
docker compose up -d
```

Os volumes persistentes são preservados.

**Atenção:** `docker compose down -v` remove os volumes e os dados
armazenados. Não utilize essa opção para uma reinicialização normal.

### Validação da containerização

O ambiente foi validado em 01/12/2026, com PostgreSQL 16.13,
Java 25.0.5.1 e Spring Boot 3.5.16.

| Indicador | Resultado |
| --- | --- |
| Inicialização em banco vazio | 13 migrations aplicadas |
| Actuator | UP |
| Permissões de escrita | Cinco diretórios validados |
| Registros esperados / persistidos | 3 / 3 |
| Registros pendentes | 0 |
| Carga lógica | CONCLUIDA |
| Arquivo processado | 319 bytes |
| Recriação dos containers | Dados e arquivo preservados |
| Flyway após recriação | Schema V13, sem novas migrations |

Após a revisão das configurações, a imagem foi reconstruída e validada
novamente: banco existente com schema V13 (startup de 5,304 s) e banco
vazio com aplicação das 13 migrations (startup de 6,444 s), ambos com
Actuator UP.

A validação comprova o fluxo funcional e a persistência nesse ambiente,
mas não representa certificação de prontidão para produção.

------------------------------------------------------------------------

## 🗺️ Roadmap

### Core de ingestão e Batch

- [x] WatchService
- [x] Validação de formato, cabeçalho e metadados
- [x] Estabilidade e retry
- [x] Movimentação entre diretórios
- [x] Colisão de nomes
- [x] Spring Batch Job/Step
- [x] FlatFileItemReader
- [x] ItemProcessor
- [x] JdbcBatchItemWriter
- [x] PostgreSQL
- [x] Chunk processing
- [x] Skip de registros inválidos

### Banco e confiabilidade

- [x] Flyway
- [x] `file_processing`
- [x] SHA-256 e idempotência por conteúdo
- [x] `UNIQUE` contra concorrência
- [x] `file_rejection` e `/rejeitados`
- [x] `final_file_path`
- [x] Recuperação de processamento abandonado
- [x] Detecção e auditoria de órfãos
- [x] Reconciliação de estados
- [x] Rastreabilidade dos registros
- [x] Restart com preservação de chunks confirmados
- [x] `logical_load` e tipos ORIGINAL / COMPLEMENTAR
- [x] Unicidade de `id_registro` por carga
- [x] Implementação da conciliação de cargas
- [x] Bloqueio pessimista da carga lógica
- [x] Controle de reserva de processamento
- [x] Controle de tentativas de reinício
- [x] Validação da integridade do reinício
- [x] Operações compensatórias

### Controle operacional

- [x] Identificação de instâncias por UUID
- [x] Registro de instâncias
- [x] Monitoramento por heartbeat
- [x] Controle de autorização
- [x] Identificação da tentativa ativa
- [x] Controle local de tentativas
- [x] Registro de encerramento da instância

### Validação final

- [x] Testes unitários
- [x] Infraestrutura de testes de integração
- [x] Testcontainers com PostgreSQL
- [x] Cenários de rollback e restart documentados
- [x] Revisar cobertura dos cenários críticos
- [x] Validar ciclo ORIGINAL / COMPLEMENTAR / CONCLUIDA
- [x] Validar reservas concorrentes e integridade do reinício
- [x] Executar a suíte completa de testes

### Performance

- [x] Executar benchmark representativo
- [x] Registrar tempo de processamento
- [x] Registrar throughput
- [x] Documentar ambiente e resultados

### Infraestrutura e entrega

- [x] Revisar `ddl-auto` para uso consistente do Flyway
- [x] Docker Compose para execução reproduzível
- [x] Consolidar instruções de execução
- [x] Atualizar documentação com resultados finais
- [ ] Definir versão e validar o artefato final
- [ ] Publicar release do MVP

------------------------------------------------------------------------

## 🏁 Critérios de conclusão do MVP

O MVP será considerado concluído quando:

- o fluxo principal de ingestão e processamento estiver validado;
- o ciclo de cargas originais e complementares estiver validado;
- os cenários críticos de restart estiverem validados;
- a integridade das operações concorrentes estiver demonstrada;
- a suíte completa de testes estiver aprovada;
- os resultados de performance estiverem documentados;
- o ambiente de execução for reproduzível;
- a documentação representar o comportamento implementado;
- a primeira release do MVP estiver publicada.

```text
Core implementado
        ↓
Validação final
        ↓
Benchmark
        ↓
Ambiente reproduzível
        ↓
Documentação
        ↓
Release do MVP
```

A conclusão do MVP não depende da implementação de novas
funcionalidades, interfaces gráficas ou arquitetura distribuída.

------------------------------------------------------------------------

## 🔮 Possíveis evoluções futuras

As funcionalidades abaixo representam possibilidades de evolução
e não fazem parte dos critérios de conclusão do MVP.

### API e reatividade

- ampliação da API REST de acompanhamento;
- Spring WebFlux;
- Server-Sent Events (SSE);
- eventos de progresso;
- dashboard.

### Observabilidade

- métricas operacionais com Micrometer;
- Prometheus;
- Grafana.

### Arquitetura distribuída

- integração com mensageria;
- eventos de chegada de arquivos;
- múltiplos workers;
- processamento distribuído;
- escalabilidade horizontal;
- orquestração de containers.

Essas evoluções poderão ser avaliadas em versões futuras,
conforme necessidades concretas e objetivos de aprendizado.

Não existe compromisso de implementação dessas funcionalidades
na versão atual.

------------------------------------------------------------------------

## 🎓 Conceitos demonstrados

```text
Java 25
Java NIO
WatchService
Files.move
Spring Boot
Spring Batch
Chunk Processing
FlatFileItemReader
ItemProcessor
JdbcBatchItemWriter
JDBC Batch
PostgreSQL
Flyway
SHA-256
Idempotência
Concorrência
Controle transacional
Bloqueio pessimista
Updates condicionais
Fault Tolerance / Skip
Rastreabilidade
Recovery
Reconciliação de estado
Processamento parcial controlado
Restart com estado persistido
Carga lógica ORIGINAL / COMPLEMENTAR
Unicidade de registros por carga
Conciliação de cargas
Controle de tentativas
Identificação de instâncias
Heartbeat
Controle de autorização
Operações compensatórias
JUnit
Mockito
Testcontainers
Docker
Docker Compose
Volumes persistentes
```

------------------------------------------------------------------------

## ⚠️ Limitações do MVP

O File Pulse possui finalidade educacional e demonstrativa.

A versão atual não oferece garantias de:

- atomicidade distribuída entre filesystem e PostgreSQL;
- escalabilidade horizontal comprovada;
- alta disponibilidade validada;
- observabilidade completa de produção;
- capacidade máxima de processamento independente do ambiente;
- interface gráfica de administração.

Os mecanismos de confiabilidade implementados não representam
uma certificação de prontidão para ambientes produtivos críticos.
A interrupção abrupta entre a finalização do processamento e a
conciliação da carga lógica não foi especificamente validada.
A cobertura percentual de código não foi mensurada.

------------------------------------------------------------------------

## 🔎 Princípios do projeto

**Não carregar grandes arquivos inteiros em memória.** A leitura
permanece incremental.

**Não confiar no nome do arquivo para idempotência.** A identidade
técnica é baseada no conteúdo.

**Não confiar apenas em um `SELECT` para impedir concorrência.**
A garantia final pertence ao banco.

**Não sobrescrever arquivos silenciosamente.** Colisões devem ser
preservadas e rastreáveis.

**Não assumir atomicidade entre filesystem e PostgreSQL.**
Inconsistências possíveis devem ser detectáveis e reconciliáveis.

**Não reprocessar automaticamente um arquivo potencialmente parcial.**
Chunks já confirmados precisam ser considerados.

**Não confundir uma tentativa operacional com a identidade do Job.**
O restart deve preservar o estado persistido pelo Spring Batch.

**Não permitir operações sobre cargas concluídas.** A integridade
do estado de negócio deve ser preservada.

**Não declarar otimizações sem benchmark.** Resultados de performance
devem ser sustentados por medições.

**Não adicionar complexidade sem necessidade concreta.** O escopo
do MVP deve permanecer controlado.

------------------------------------------------------------------------

## 📄 Licença

Este projeto está disponível para fins de estudo, experimentação
e demonstração técnica.

------------------------------------------------------------------------

## 👨‍💻 Autor

**Jards Guimarães**

Backend Developer | Java | Spring Boot | Quarkus

------------------------------------------------------------------------

> **File Pulse** --- processamento confiável de arquivos com
> integridade, resiliência e rastreabilidade.
