package br.com.jards.filepulse.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemWriter;
import org.springframework.batch.test.MetaDataInstanceFactory;
import org.springframework.batch.test.StepScopeTestUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import br.com.jards.filepulse.batch.enums.TipoArquivoCsv;
import br.com.jards.filepulse.batch.model.Cliente;
import br.com.jards.filepulse.batch.repository.CargaLogicaRepository;
import br.com.jards.filepulse.batch.repository.ProcessamentoArquivoRepository;
import br.com.jards.filepulse.batch.service.IdentidadeInstanciaService;
import br.com.jards.filepulse.batch.service.MonitoramentoInstanciaService;

@SpringBootTest
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class FencingTransacionalIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ProcessamentoArquivoRepository processamentoArquivoRepository;

    @Autowired
    private CargaLogicaRepository cargaLogicaRepository;

    @Autowired
    private IdentidadeInstanciaService identidadeInstanciaService;

    @Autowired
    private MonitoramentoInstanciaService monitoramentoInstanciaService;

    @Autowired
    @Qualifier("customerItemWriterProtegido")
    private ItemWriter<Cliente> escritorProtegido;

    private TransactionTemplate transacao;

    private Long idCargaLogica;
    private Long idProcessamentoArquivo;

    private UUID idTentativa;
    private UUID idInstancia;

    @BeforeEach
    void configurar() {

        transacao = new TransactionTemplate(transactionManager);

        idTentativa = UUID.randomUUID();
        idInstancia = identidadeInstanciaService.obterIdInstancia();

        assertTrue(
                monitoramentoInstanciaService.instanciaAutorizada(),
                "A instância deve estar autorizada antes do teste");

        idCargaLogica = cargaLogicaRepository.criar(
                "FENCING-" + UUID.randomUUID(),
                10L).id();

        idProcessamentoArquivo = criarProcessamento(idInstancia);
    }

    @Test
    void devePermitirGravacaoComTentativaAtiva() throws Exception {

        executarNoEscopoDaEtapa(idTentativa, () -> {

            transacao.executeWithoutResult(status -> gravarCliente());
        });

        assertEquals(1L, contarRegistros());
    }

    @Test
    void naoDeveGravarComTentativaInvalida() {

        UUID tentativaInvalida = UUID.randomUUID();

        IllegalStateException excecao = assertThrows(
                IllegalStateException.class,
                () -> executarNoEscopoDaEtapa(
                        tentativaInvalida,
                        () -> transacao.executeWithoutResult(
                                status -> gravarCliente())));

        assertTrue(excecao.getMessage().contains(
                "Tentativa sem autorização persistente"));

        assertEquals(0L, contarRegistros());
    }

    @Test
    void naoDeveGravarComInstanciaDivergente() {

        UUID outraInstancia = UUID.randomUUID();

        idProcessamentoArquivo = criarProcessamento(outraInstancia);

        IllegalStateException excecao = assertThrows(
                IllegalStateException.class,
                () -> executarNoEscopoDaEtapa(
                        idTentativa,
                        () -> transacao.executeWithoutResult(
                                status -> gravarCliente())));

        assertTrue(excecao.getMessage().contains(
                "Tentativa sem autorização persistente"));

        assertEquals(0L, contarRegistros());
    }

    @Test
    void naoDeveAutorizarForaDeTransacao() {

        IllegalStateException excecao = assertThrows(
                IllegalStateException.class,
                () -> executarNoEscopoDaEtapa(
                        idTentativa,
                        this::gravarCliente));

        assertTrue(excecao.getMessage().contains(
                "dentro de uma transação ativa"));

        assertEquals(0L, contarRegistros());
    }

    @Test
    void deveManterBloqueioAteCommit() throws Exception {

        executarNoEscopoDaEtapa(idTentativa, () -> {

            transacao.executeWithoutResult(status -> {

                gravarCliente();

                assertEquals(1L, contarRegistros());

                verificarBloqueioMantido();
            });
        });

        assertEquals(1L, contarRegistros());

        verificarBloqueioLiberado();
    }

    @Test
    void deveDesfazerGravacaoELiberarBloqueioAposRollback()
            throws Exception {

        executarNoEscopoDaEtapa(idTentativa, () -> {

            transacao.executeWithoutResult(status -> {

                gravarCliente();

                assertEquals(1L, contarRegistros());

                verificarBloqueioMantido();

                status.setRollbackOnly();
            });
        });

        assertEquals(0L, contarRegistros());

        verificarBloqueioLiberado();
    }

    private Long criarProcessamento(UUID instancia) {

        String hash = UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", "");

        return processamentoArquivoRepository.criar(
                "fencing.csv",
                "/tmp/fencing-" + UUID.randomUUID() + ".csv",
                hash,
                idCargaLogica,
                TipoArquivoCsv.ORIGINAL,
                idTentativa,
                instancia);
    }

    private Cliente criarCliente() {

        return new Cliente(
                idProcessamentoArquivo,
                idCargaLogica,
                "REG-000001",
                "Cliente Teste Fencing",
                "52998224725",
                "0001",
                "123456",
                new BigDecimal("100.00"),
                "11/26");
    }

    private void gravarCliente() {

        try {

            escritorProtegido.write(
                    new Chunk<>(criarCliente()));

        } catch (RuntimeException e) {

            throw e;

        } catch (Exception e) {

            throw new IllegalStateException(
                    "Falha inesperada durante a gravação do cliente",
                    e);
        }
    }

    private long contarRegistros() {

        return processamentoArquivoRepository
                .contarRegistrosGravados(idProcessamentoArquivo);
    }

    private void executarNoEscopoDaEtapa(
            UUID tentativa,
            Runnable operacao) throws Exception {

        JobExecution jobExecution = MetaDataInstanceFactory.createJobExecution(
                "fileProcessingJob",
                1L,
                1L,
                new JobParametersBuilder()
                        .addLong(
                                "fileProcessingId",
                                idProcessamentoArquivo)
                        .addString(
                                "attemptId",
                                tentativa.toString())
                        .toJobParameters());

        StepExecution stepExecution = jobExecution.createStepExecution(
                "etapaProcessamentoClientes");

        StepScopeTestUtils.doInStepScope(
                stepExecution,
                () -> {

                    operacao.run();

                    return null;
                });
    }

    private void verificarBloqueioMantido() {

        SQLException excecao = assertThrows(
                SQLException.class,
                this::tentarBloquearEmOutraConexao);

        assertEquals(
                "55P03",
                excecao.getSQLState(),
                "O PostgreSQL deve informar que o registro está bloqueado");
    }

    private void verificarBloqueioLiberado() {

        assertDoesNotThrow(
                this::tentarBloquearEmOutraConexao,
                "O bloqueio deve ser liberado após o término da transação");
    }

    private void tentarBloquearEmOutraConexao() throws SQLException {

        String sql = """
                SELECT id
                FROM file_processing
                WHERE id = ?
                FOR NO KEY UPDATE NOWAIT
                """;

        try (Connection conexao = dataSource.getConnection()) {

            conexao.setAutoCommit(false);

            try (PreparedStatement declaracao = conexao.prepareStatement(sql)) {

                declaracao.setLong(1, idProcessamentoArquivo);

                try (var resultado = declaracao.executeQuery()) {

                    assertTrue(
                            resultado.next(),
                            "O processamento deve existir");
                }

            } finally {

                conexao.rollback();
            }
        }
    }
}
