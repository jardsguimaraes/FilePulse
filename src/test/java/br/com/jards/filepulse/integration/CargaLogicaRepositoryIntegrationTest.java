package br.com.jards.filepulse.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import br.com.jards.filepulse.FilepulseApplication;
import br.com.jards.filepulse.batch.enums.StatusCargaLogica;
import br.com.jards.filepulse.batch.enums.StatusProcessamentoArquivo;
import br.com.jards.filepulse.batch.enums.TipoArquivoCsv;
import br.com.jards.filepulse.batch.repository.CargaLogicaRepository;
import br.com.jards.filepulse.batch.repository.ProcessamentoArquivoRepository;
import br.com.jards.filepulse.batch.service.CargaLogicaService;

@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(classes = FilepulseApplication.class)
@Testcontainers
class CargaLogicaRepositoryIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired
    private CargaLogicaRepository repository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private CargaLogicaService cargaLogicaService;

    @Autowired
    private ProcessamentoArquivoRepository processamentoArquivoRepository;

    @BeforeEach
    void limparDados() {
        jdbcTemplate.update("DELETE FROM customer");
        jdbcTemplate.update("DELETE FROM file_processing");
        jdbcTemplate.update("DELETE FROM logical_load");
    }

    @Test
    void deveCriarCargaIncompleta() {
        var carga = repository.criar(novoIdentificador(), 3);

        assertNotNull(carga.id());
        assertEquals(3L, carga.totalRegistros());
        assertEquals(StatusCargaLogica.INCOMPLETA, carga.status());
    }

    @Test
    void deveBuscarCargaPeloIdentificador() {
        var criada = repository.criar(novoIdentificador(), 5);

        var encontrada = repository.buscarPorId(criada.idCarga());

        assertTrue(encontrada.isPresent());
        assertEquals(criada, encontrada.orElseThrow());
    }

    @Test
    void deveRetornarVazioQuandoCargaNaoExiste() {
        var resultado = repository.buscarPorId("INEXISTENTE");

        assertTrue(resultado.isEmpty());
    }

    @Test
    void deveImpedirIdentificadorDuplicado() {
        String identificador = novoIdentificador();

        repository.criar(identificador, 3);

        assertThrows(DataIntegrityViolationException.class,
                () -> repository.criar(identificador, 3));
    }

    @Test
    void deveRejeitarTotalZero() {
        assertThrows(DataIntegrityViolationException.class,
                () -> repository.criar(novoIdentificador(), 0));
    }

    @Test
    void deveRejeitarTotalNegativo() {
        assertThrows(DataIntegrityViolationException.class,
                () -> repository.criar(novoIdentificador(), -1));
    }

    @Test
    void deveManterIncompletaSemRegistros() {
        var carga = repository.criar(novoIdentificador(), 2);

        assertFalse(repository.concluirSeCompleta(carga.id()));
        assertEquals(StatusCargaLogica.INCOMPLETA,
                buscarStatus(carga.id()));
    }

    @Test
    void deveManterIncompletaComRegistrosInsuficientes() {
        var carga = repository.criar(novoIdentificador(), 2);

        inserirCliente(carga.id(), "REG-000001");

        assertFalse(repository.concluirSeCompleta(carga.id()));
        assertEquals(StatusCargaLogica.INCOMPLETA,
                buscarStatus(carga.id()));
    }

    @Test
    void deveConcluirQuandoQuantidadeForExata() {
        var carga = repository.criar(novoIdentificador(), 2);

        inserirCliente(carga.id(), "REG-000001");
        inserirCliente(carga.id(), "REG-000002");

        assertTrue(repository.concluirSeCompleta(carga.id()));
        assertEquals(StatusCargaLogica.CONCLUIDA,
                buscarStatus(carga.id()));

        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT completed_at FROM logical_load WHERE id = ?",
                java.sql.Timestamp.class,
                carga.id()));
    }

    @Test
    void deveImpedirConclusaoComProcessamentoAtivo() {
        var carga = repository.criar(novoIdentificador(), 1);

        inserirCliente(carga.id(), "REG-000001");
        inserirProcessamento(carga.id(), "PROCESSANDO");

        assertFalse(repository.concluirSeCompleta(carga.id()));
        assertEquals(StatusCargaLogica.INCOMPLETA,
                buscarStatus(carga.id()));
    }

    @Test
    void deveImpedirNovaConclusaoDeCargaConcluida() {
        var carga = repository.criar(novoIdentificador(), 1);

        inserirCliente(carga.id(), "REG-000001");

        assertTrue(repository.concluirSeCompleta(carga.id()));
        assertFalse(repository.concluirSeCompleta(carga.id()));
    }

    @Test
    void deveDesfazerCriacaoQuandoTransacaoFalhar() {
        String identificador = novoIdentificador();

        var transacao = new TransactionTemplate(transactionManager);

        assertThrows(IllegalStateException.class, () -> transacao.execute(status -> {
            repository.criar(identificador, 2);
            throw new IllegalStateException("Falha simulada");
        }));

        assertTrue(repository.buscarPorId(identificador).isEmpty());
    }

    @Test
    void deveBuscarCargaPeloIdNumerico() {

        var criada = repository.criar(novoIdentificador(), 5);

        var encontrada = repository.buscarPorId(criada.id());

        assertTrue(encontrada.isPresent());
        assertEquals(criada, encontrada.orElseThrow());
    }

    @Test
    void deveRetornarVazioQuandoIdNumericoNaoExiste() {

        var resultado = repository.buscarPorId(-1L);

        assertTrue(resultado.isEmpty());
    }

    @Test
    void deveBloquearSegundaTransacaoAtePrimeiraFinalizar()
            throws Exception {

        var carga = repository.criar(novoIdentificador(), 2);

        var bloqueioAdquirido = new CountDownLatch(1);
        var liberarPrimeira = new CountDownLatch(1);
        var segundaIniciada = new CountDownLatch(1);

        var executor = Executors.newFixedThreadPool(2);

        try {
            var primeira = executor.submit(() -> {
                var transacao = new TransactionTemplate(transactionManager);

                transacao.executeWithoutResult(status -> {
                    repository.bloquearCarga(carga.id());
                    bloqueioAdquirido.countDown();

                    try {
                        if (!liberarPrimeira.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException(
                                    "Tempo esgotado aguardando liberação");
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                });
            });

            assertTrue(bloqueioAdquirido.await(10, TimeUnit.SECONDS));

            var segunda = executor.submit(() -> {
                var transacao = new TransactionTemplate(transactionManager);

                transacao.executeWithoutResult(status -> {
                    segundaIniciada.countDown();
                    repository.bloquearCarga(carga.id());
                });
            });

            assertTrue(segundaIniciada.await(10, TimeUnit.SECONDS));

            assertThrows(
                    java.util.concurrent.TimeoutException.class,
                    () -> segunda.get(300, TimeUnit.MILLISECONDS));

            liberarPrimeira.countDown();

            primeira.get(10, TimeUnit.SECONDS);
            segunda.get(10, TimeUnit.SECONDS);

        } finally {
            liberarPrimeira.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void deveReservarReinicioDeCargaIncompleta() {

        var carga = repository.criar(novoIdentificador(), 2);

        Long idProcessamento = criarProcessamentoFalho(carga.id());

        UUID idTentativa = UUID.randomUUID();
        UUID idInstancia = UUID.randomUUID();

        boolean reservado = cargaLogicaService.reservarTentativaReinicio(
                carga.id(),
                idProcessamento,
                idTentativa,
                idInstancia,
                "./files/erro/teste.csv");

        assertTrue(reservado);

        var processamento = processamentoArquivoRepository
                .buscarPorId(idProcessamento)
                .orElseThrow();

        assertEquals(
                StatusProcessamentoArquivo.PROCESSANDO,
                processamento.status());

        assertTrue(processamentoArquivoRepository.tentativaEstaAtiva(
                idProcessamento,
                idTentativa));

        assertEquals(
                StatusCargaLogica.INCOMPLETA,
                buscarStatus(carga.id()));
    }

    @Test
    void deveImpedirReinicioDeCargaConcluida() {

        var carga = repository.criar(novoIdentificador(), 1);

        Long idProcessamento = criarProcessamentoFalho(carga.id());

        inserirCliente(carga.id(), "REG-000001");

        assertTrue(cargaLogicaService.conciliarCarga(carga.id()));

        UUID idTentativa = UUID.randomUUID();
        UUID idInstancia = UUID.randomUUID();

        var exception = assertThrows(
                IllegalStateException.class,
                () -> cargaLogicaService.reservarTentativaReinicio(
                        carga.id(),
                        idProcessamento,
                        idTentativa,
                        idInstancia,
                        "./files/erro/teste.csv"));

        assertTrue(exception.getMessage().contains("CONCLUIDA"));

        var processamento = processamentoArquivoRepository
                .buscarPorId(idProcessamento)
                .orElseThrow();

        assertEquals(
                StatusProcessamentoArquivo.FALHOU,
                processamento.status());

        assertEquals(
                "./files/erro/teste.csv",
                processamento.caminhoFinalArquivo());

        assertFalse(processamentoArquivoRepository.tentativaEstaAtiva(
                idProcessamento,
                idTentativa));

        assertEquals(
                StatusCargaLogica.CONCLUIDA,
                buscarStatus(carga.id()));
    }

    @Test
    void deveImpedirReinicioQuandoConciliacaoConcluiPrimeiro()
            throws Exception {

        var carga = repository.criar(novoIdentificador(), 1);

        Long idProcessamento = criarProcessamentoFalho(carga.id());

        inserirCliente(carga.id(), "REG-000001");

        UUID idTentativa = UUID.randomUUID();
        UUID idInstancia = UUID.randomUUID();

        var conciliacaoRealizada = new CountDownLatch(1);
        var liberarTransacao = new CountDownLatch(1);
        var reinicioIniciado = new CountDownLatch(1);

        var executor = Executors.newFixedThreadPool(2);

        try {

            var conciliacao = executor.submit(() -> {

                var transacao = new TransactionTemplate(
                        transactionManager);

                transacao.executeWithoutResult(status -> {

                    boolean concluida = cargaLogicaService
                            .conciliarCarga(carga.id());

                    assertTrue(concluida);

                    conciliacaoRealizada.countDown();

                    try {
                        if (!liberarTransacao.await(
                                10, TimeUnit.SECONDS)) {

                            throw new IllegalStateException(
                                    "Tempo esgotado aguardando liberação");
                        }

                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                });
            });

            assertTrue(conciliacaoRealizada.await(
                    10, TimeUnit.SECONDS));

            var reinicio = executor.submit(() -> {

                reinicioIniciado.countDown();

                return cargaLogicaService.reservarTentativaReinicio(
                        carga.id(),
                        idProcessamento,
                        idTentativa,
                        idInstancia,
                        "./files/erro/teste.csv");
            });

            assertTrue(reinicioIniciado.await(
                    10, TimeUnit.SECONDS));

            assertThrows(
                    java.util.concurrent.TimeoutException.class,
                    () -> reinicio.get(
                            300, TimeUnit.MILLISECONDS));

            liberarTransacao.countDown();

            conciliacao.get(10, TimeUnit.SECONDS);

            var exception = assertThrows(
                    java.util.concurrent.ExecutionException.class,
                    () -> reinicio.get(
                            10, TimeUnit.SECONDS));

            assertInstanceOf(
                    IllegalStateException.class,
                    exception.getCause());

            assertTrue(exception.getCause()
                    .getMessage()
                    .contains("CONCLUIDA"));

            assertEquals(
                    StatusCargaLogica.CONCLUIDA,
                    buscarStatus(carga.id()));

            var processamento = processamentoArquivoRepository
                    .buscarPorId(idProcessamento)
                    .orElseThrow();

            assertEquals(
                    StatusProcessamentoArquivo.FALHOU,
                    processamento.status());

            assertEquals(
                    "./files/erro/teste.csv",
                    processamento.caminhoFinalArquivo());

            assertFalse(
                    processamentoArquivoRepository
                            .tentativaEstaAtiva(
                                    idProcessamento,
                                    idTentativa));

        } finally {
            liberarTransacao.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void deveImpedirReinicioDeProcessamentoVinculadoAOutraCarga() {

        var primeiraCarga = repository.criar(
                novoIdentificador(), 2);

        var segundaCarga = repository.criar(
                novoIdentificador(), 2);

        Long idProcessamento = criarProcessamentoFalho(
                primeiraCarga.id());

        UUID idTentativa = UUID.randomUUID();
        UUID idInstancia = UUID.randomUUID();

        var exception = assertThrows(
                IllegalArgumentException.class,
                () -> cargaLogicaService.reservarTentativaReinicio(
                        segundaCarga.id(),
                        idProcessamento,
                        idTentativa,
                        idInstancia,
                        "./files/erro/teste.csv"));

        assertEquals(
                "O processamento %d não pertence à carga lógica %d"
                        .formatted(
                                idProcessamento,
                                segundaCarga.id()),
                exception.getMessage());

        var processamento = processamentoArquivoRepository
                .buscarPorId(idProcessamento)
                .orElseThrow();

        assertEquals(
                StatusProcessamentoArquivo.FALHOU,
                processamento.status());

        assertEquals(
                "./files/erro/teste.csv",
                processamento.caminhoFinalArquivo());

        assertEquals(
                primeiraCarga.id(),
                processamentoArquivoRepository
                        .buscarIdCargaLogica(idProcessamento));

        assertFalse(
                processamentoArquivoRepository.tentativaEstaAtiva(
                        idProcessamento,
                        idTentativa));

        assertEquals(
                StatusCargaLogica.INCOMPLETA,
                buscarStatus(primeiraCarga.id()));

        assertEquals(
                StatusCargaLogica.INCOMPLETA,
                buscarStatus(segundaCarga.id()));
    }

    @Test
    void deveDesfazerReservaDeReinicioQuandoTransacaoFalhar() {

        var carga = repository.criar(
                novoIdentificador(), 2);

        Long idProcessamento = criarProcessamentoFalho(
                carga.id());

        UUID idTentativa = UUID.randomUUID();
        UUID idInstancia = UUID.randomUUID();

        var transacao = new TransactionTemplate(
                transactionManager);

        var exception = assertThrows(
                IllegalStateException.class,
                () -> transacao.executeWithoutResult(status -> {

                    boolean reservado = cargaLogicaService
                            .reservarTentativaReinicio(
                                    carga.id(),
                                    idProcessamento,
                                    idTentativa,
                                    idInstancia,
                                    "./files/erro/teste.csv");

                    assertTrue(reservado);

                    assertTrue(
                            processamentoArquivoRepository
                                    .tentativaEstaAtiva(
                                            idProcessamento,
                                            idTentativa));

                    throw new IllegalStateException(
                            "Falha simulada após reserva");
                }));

        assertEquals(
                "Falha simulada após reserva",
                exception.getMessage());

        var processamento = processamentoArquivoRepository
                .buscarPorId(idProcessamento)
                .orElseThrow();

        assertEquals(
                StatusProcessamentoArquivo.FALHOU,
                processamento.status());

        assertEquals(
                "./files/erro/teste.csv",
                processamento.caminhoFinalArquivo());

        assertFalse(
                processamentoArquivoRepository.tentativaEstaAtiva(
                        idProcessamento,
                        idTentativa));

        assertEquals(
                StatusCargaLogica.INCOMPLETA,
                buscarStatus(carga.id()));

        UUID novaTentativa = UUID.randomUUID();

        assertTrue(
                cargaLogicaService.reservarTentativaReinicio(
                        carga.id(),
                        idProcessamento,
                        novaTentativa,
                        idInstancia,
                        "./files/erro/teste.csv"));

        assertTrue(
                processamentoArquivoRepository.tentativaEstaAtiva(
                        idProcessamento,
                        novaTentativa));
    }

    @Test
    void deveManterCargaIncompletaQuandoQuantidadeForSuperiorAoEsperado() {

        var carga = repository.criar(
                novoIdentificador(), 2);

        inserirCliente(carga.id(), "REG-000001");
        inserirCliente(carga.id(), "REG-000002");
        inserirCliente(carga.id(), "REG-000003");

        boolean concluida = cargaLogicaService.conciliarCarga(
                carga.id());

        assertFalse(concluida);

        assertEquals(
                StatusCargaLogica.INCOMPLETA,
                buscarStatus(carga.id()));

        assertNull(jdbcTemplate.queryForObject(
                """
                        SELECT completed_at
                        FROM logical_load
                        WHERE id = ?
                        """,
                java.sql.Timestamp.class,
                carga.id()));

        assertEquals(
                3L,
                jdbcTemplate.queryForObject(
                        """
                                SELECT COUNT(*)
                                FROM customer
                                WHERE logical_load_id = ?
                                """,
                        Long.class,
                        carga.id()));
    }

    @Test
    void deveImpedirConclusaoQuandoReinicioReservaPrimeiro()
            throws Exception {

        var carga = repository.criar(novoIdentificador(), 1);

        Long idProcessamento = criarProcessamentoFalho(carga.id());

        inserirCliente(carga.id(), "REG-000001");

        UUID idTentativa = UUID.randomUUID();
        UUID idInstancia = UUID.randomUUID();

        var reservaRealizada = new CountDownLatch(1);
        var liberarTransacao = new CountDownLatch(1);
        var conciliacaoIniciada = new CountDownLatch(1);

        var executor = Executors.newFixedThreadPool(2);

        try {

            var reinicio = executor.submit(() -> {

                var transacao = new TransactionTemplate(
                        transactionManager);

                transacao.executeWithoutResult(status -> {

                    boolean reservado = cargaLogicaService
                            .reservarTentativaReinicio(
                                    carga.id(),
                                    idProcessamento,
                                    idTentativa,
                                    idInstancia,
                                    "./files/erro/teste.csv");

                    assertTrue(reservado);

                    reservaRealizada.countDown();

                    try {
                        if (!liberarTransacao.await(
                                10, TimeUnit.SECONDS)) {

                            throw new IllegalStateException(
                                    "Tempo esgotado aguardando liberação");
                        }

                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                });
            });

            assertTrue(reservaRealizada.await(
                    10, TimeUnit.SECONDS));

            var conciliacao = executor.submit(() -> {

                conciliacaoIniciada.countDown();

                return cargaLogicaService.conciliarCarga(
                        carga.id());
            });

            assertTrue(conciliacaoIniciada.await(
                    10, TimeUnit.SECONDS));

            assertThrows(
                    java.util.concurrent.TimeoutException.class,
                    () -> conciliacao.get(
                            300, TimeUnit.MILLISECONDS));

            liberarTransacao.countDown();

            reinicio.get(10, TimeUnit.SECONDS);

            assertFalse(conciliacao.get(
                    10, TimeUnit.SECONDS));

            assertEquals(
                    StatusCargaLogica.INCOMPLETA,
                    buscarStatus(carga.id()));

            assertTrue(
                    processamentoArquivoRepository
                            .tentativaEstaAtiva(
                                    idProcessamento,
                                    idTentativa));

        } finally {
            liberarTransacao.countDown();
            executor.shutdownNow();
        }
    }

    private String novoIdentificador() {
        return "TEST-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private StatusCargaLogica buscarStatus(Long idCarga) {
        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM logical_load WHERE id = ?",
                String.class,
                idCarga);

        return StatusCargaLogica.valueOf(status);
    }

    private void inserirCliente(Long idCarga, String identificador) {
        jdbcTemplate.update("""
                INSERT INTO customer (
                    name, cpf, agency, account, value,
                    reference_month, logical_load_id, record_identifier
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                "Cliente Teste",
                "12345678901",
                "0001",
                "12345",
                100.00,
                "11/26",
                idCarga,
                identificador);
    }

    private void inserirProcessamento(Long idCarga, String status) {
        String identificador = UUID.randomUUID().toString();

        jdbcTemplate.update("""
                INSERT INTO file_processing (
                    file_name, file_path, file_hash,
                    status, logical_load_id, file_type
                )
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                "teste.csv",
                "/tmp/teste.csv",
                identificador,
                status,
                idCarga,
                "ORIGINAL");
    }

    public Optional<StatusCargaLogica> buscarStatusPorId(Long idCargaLogica) {
        String sql = """
                SELECT status
                FROM logical_load
                WHERE id = ?
                """;

        return jdbcTemplate.query(
                sql,
                (rs, rowNUm) -> StatusCargaLogica.valueOf(rs.getString("status")),
                idCargaLogica)
                .stream()
                .findFirst();
    }

    private Long criarProcessamentoFalho(Long idCargaLogica) {

        UUID idTentativa = UUID.randomUUID();
        UUID idInstancia = UUID.randomUUID();

        Long idProcessamento = processamentoArquivoRepository.criar(
                "teste.csv",
                "./files/processamento/teste.csv",
                UUID.randomUUID().toString(),
                idCargaLogica,
                TipoArquivoCsv.ORIGINAL,
                idTentativa,
                idInstancia);

        processamentoArquivoRepository.finalizar(
                idProcessamento,
                idTentativa,
                StatusProcessamentoArquivo.FALHOU,
                0L,
                0L,
                0L,
                "Falha simulada",
                "./files/erro/teste.csv");

        return idProcessamento;
    }
}
