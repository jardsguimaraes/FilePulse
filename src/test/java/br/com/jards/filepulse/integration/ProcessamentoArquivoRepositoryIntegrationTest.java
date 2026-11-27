package br.com.jards.filepulse.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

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
import br.com.jards.filepulse.batch.enums.StatusProcessamentoArquivo;
import br.com.jards.filepulse.batch.enums.TipoArquivoCsv;
import br.com.jards.filepulse.batch.exception.TransicaoStatusInvalidaException;
import br.com.jards.filepulse.batch.repository.CargaLogicaRepository;
import br.com.jards.filepulse.batch.repository.ProcessamentoArquivoRepository;

@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(classes = FilepulseApplication.class)
@Testcontainers
class ProcessamentoArquivoRepositoryIntegrationTest {

        private static final UUID ID_INSTANCIA = UUID.randomUUID();

        @Container
        @ServiceConnection
        static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

        @Autowired
        private ProcessamentoArquivoRepository repository;

        @Autowired
        private CargaLogicaRepository cargaLogicaRepository;

        @Autowired
        private JdbcTemplate jdbcTemplate;

        @Autowired
        private PlatformTransactionManager transactionManager;

        private final Map<Long, UUID> tentativas = new HashMap<>();

        @BeforeEach
        void limparDados() {
                tentativas.clear();
                jdbcTemplate.update("DELETE FROM file_processing_error");
                jdbcTemplate.update("DELETE FROM customer");
                jdbcTemplate.update("DELETE FROM file_processing");
                jdbcTemplate.update("DELETE FROM logical_load");
        }

        private Long criarCarga() {
                return cargaLogicaRepository.criar(
                                "TEST-" + UUID.randomUUID(), 10).id();
        }

        private String novoHash() {
                return UUID.randomUUID().toString().replace("-", "")
                                + UUID.randomUUID().toString().replace("-", "");
        }

        private Long criarProcessamento() {
                UUID tentativa = UUID.randomUUID();
                Long id = repository.criar(
                                "dados.csv",
                                "/files/entrada/dados.csv",
                                novoHash(),
                                criarCarga(),
                                TipoArquivoCsv.ORIGINAL, tentativa, ID_INSTANCIA);
                tentativas.put(id, tentativa);
                return id;
        }

        @Test
        void deveCriarProcessamentoComStatusInicial() {
                Long id = criarProcessamento();

                var processamento = repository.buscarPorId(id).orElseThrow();

                assertNotNull(id);
                assertEquals(StatusProcessamentoArquivo.PROCESSANDO,
                                processamento.status());
                assertEquals("dados.csv", processamento.nomeArquivo());
                assertEquals("/files/entrada/dados.csv",
                                processamento.caminhoArquivo());
                assertEquals(0L, processamento.quantidadeLida());
                assertEquals(0L, processamento.quantidadeGravada());
                assertEquals(0L, processamento.quantidadeIgnorada());
                assertNotNull(processamento.iniciadoEm());
                assertNull(processamento.finalizadoEm());
        }

        @Test
        void deveAssociarProcessamentoACargaLogica() {
                Long idCarga = criarCarga();

                Long idProcessamento = repository.criar(
                                "original.csv",
                                "/files/entrada/original.csv",
                                novoHash(),
                                idCarga,
                                TipoArquivoCsv.ORIGINAL, UUID.randomUUID(), ID_INSTANCIA);

                assertEquals(idCarga,
                                repository.buscarIdCargaLogica(idProcessamento));

                String tipo = jdbcTemplate.queryForObject(
                                "SELECT file_type FROM file_processing WHERE id = ?",
                                String.class, idProcessamento);

                assertEquals("ORIGINAL", tipo);
        }

        @Test
        void deveCriarArquivoComplementar() {
                Long id = repository.criar(
                                "complementar.csv",
                                "/files/entrada/complementar.csv",
                                novoHash(),
                                criarCarga(),
                                TipoArquivoCsv.COMPLEMENTAR, UUID.randomUUID(), ID_INSTANCIA);

                String tipo = jdbcTemplate.queryForObject(
                                "SELECT file_type FROM file_processing WHERE id = ?",
                                String.class, id);

                assertEquals("COMPLEMENTAR", tipo);
        }

        @Test
        void deveImpedirHashDuplicado() {
                Long idCarga = criarCarga();
                String hash = novoHash();

                repository.criar("a.csv", "/a.csv", hash,
                                idCarga, TipoArquivoCsv.ORIGINAL, UUID.randomUUID(), ID_INSTANCIA);

                assertThrows(DataIntegrityViolationException.class,
                                () -> repository.criar(
                                                "b.csv", "/b.csv", hash,
                                                idCarga, TipoArquivoCsv.COMPLEMENTAR, UUID.randomUUID(), ID_INSTANCIA));
        }

        @Test
        void deveRejeitarCargaLogicaInexistente() {
                assertThrows(DataIntegrityViolationException.class,
                                () -> repository.criar(
                                                "dados.csv", "/dados.csv", novoHash(),
                                                -999L, TipoArquivoCsv.ORIGINAL, UUID.randomUUID(), ID_INSTANCIA));
        }

        @Test
        void deveRejeitarCargaLogicaNula() {
                assertThrows(NullPointerException.class,
                                () -> repository.criar(
                                                "dados.csv", "/dados.csv", novoHash(),
                                                null, TipoArquivoCsv.ORIGINAL, UUID.randomUUID(), ID_INSTANCIA));
        }

        @Test
        void deveRejeitarTipoArquivoNulo() {
                assertThrows(NullPointerException.class,
                                () -> repository.criar(
                                                "dados.csv", "/dados.csv", novoHash(),
                                                criarCarga(), null, UUID.randomUUID(), ID_INSTANCIA));
        }

        @Test
        void deveConsultarExistenciaPorHash() {
                String hash = novoHash();

                assertFalse(repository.existePorHash(hash));

                repository.criar("dados.csv", "/dados.csv", hash,
                                criarCarga(), TipoArquivoCsv.ORIGINAL, UUID.randomUUID(), ID_INSTANCIA);

                assertTrue(repository.existePorHash(hash));
        }

        @Test
        void deveBuscarProcessamentoPorCaminho() {
                Long id = criarProcessamento();

                var encontrado = repository.buscarPorCaminhoArquivo(
                                "/files/entrada/dados.csv");

                assertTrue(encontrado.isPresent());
                assertEquals(id, encontrado.orElseThrow().id());
        }

        @Test
        void deveRetornarVazioParaConsultasInexistentes() {
                assertTrue(repository.buscarPorId(-999L).isEmpty());
                assertTrue(repository.buscarPorCaminhoArquivo(
                                "/inexistente.csv").isEmpty());
        }

        @Test
        void deveFinalizarProcessamentoComSucesso() {
                Long id = criarProcessamento();

                repository.finalizar(
                                id, tentativas.get(id),
                                StatusProcessamentoArquivo.COMPLETO,
                                10L, 10L, 0L,
                                null,
                                "/files/processados/dados.csv");

                var resultado = repository.buscarPorId(id).orElseThrow();

                assertEquals(StatusProcessamentoArquivo.COMPLETO,
                                resultado.status());
                assertEquals(10L, resultado.quantidadeLida());
                assertEquals(10L, resultado.quantidadeGravada());
                assertEquals(0L, resultado.quantidadeIgnorada());
                assertEquals("/files/processados/dados.csv",
                                resultado.caminhoFinalArquivo());
                assertNotNull(resultado.finalizadoEm());
                assertNull(resultado.mensagemErro());
        }

        @Test
        void deveRegistrarFinalizacaoComFalhas() {
                Long id = criarProcessamento();

                repository.finalizar(
                                id, tentativas.get(id),
                                StatusProcessamentoArquivo.COMPLETO_COM_FALHAS,
                                10L, 8L, 2L,
                                "Dois registros ignorados",
                                "/files/processados/dados.csv");

                var resultado = repository.buscarPorId(id).orElseThrow();

                assertEquals(StatusProcessamentoArquivo.COMPLETO_COM_FALHAS,
                                resultado.status());
                assertEquals(10L, resultado.quantidadeLida());
                assertEquals(8L, resultado.quantidadeGravada());
                assertEquals(2L, resultado.quantidadeIgnorada());
                assertEquals("Dois registros ignorados",
                                resultado.mensagemErro());
        }

        @Test
        void deveBuscarSomenteCandidatosAbandonados() {
                Long antigo = criarProcessamento();
                Long recente = criarProcessamento();
                Long finalizado = criarProcessamento();

                jdbcTemplate.update("""
                                UPDATE file_processing
                                SET started_at = CURRENT_TIMESTAMP - INTERVAL '2 hours'
                                WHERE id = ?
                                """, antigo);

                jdbcTemplate.update("""
                                UPDATE file_processing
                                SET started_at = CURRENT_TIMESTAMP - INTERVAL '2 hours'
                                WHERE id = ?
                                """, finalizado);

                repository.finalizar(
                                finalizado, tentativas.get(finalizado), StatusProcessamentoArquivo.COMPLETO,
                                1L, 1L, 0L, null, "/processados/finalizado.csv");

                var candidatos = repository.buscarCandidatosAbandonados(
                                LocalDateTime.now().minusHours(1));

                assertTrue(candidatos.stream().anyMatch(p -> p.idProcessamentoArquivo().equals(antigo)));
                assertFalse(candidatos.stream().anyMatch(p -> p.idProcessamentoArquivo().equals(recente)));
                assertFalse(candidatos.stream().anyMatch(p -> p.idProcessamentoArquivo().equals(finalizado)));
        }

        @Test
        void deveMarcarProcessamentoComoAbandonado() {
                Long id = criarProcessamento();

                assertTrue(repository.marcarComoAbandonado(
                                id, tentativas.get(id), "Processamento interrompido"));

                var resultado = repository.buscarPorId(id).orElseThrow();

                assertEquals(StatusProcessamentoArquivo.ABANDONADO,
                                resultado.status());
                assertEquals("Processamento interrompido",
                                resultado.mensagemErro());
                assertNull(resultado.caminhoFinalArquivo());
                assertTrue(repository.atualizarCaminhoFinalArquivo(
                                id, "/files/erro/dados.csv", StatusProcessamentoArquivo.ABANDONADO));
                assertEquals("/files/erro/dados.csv",
                                repository.buscarPorId(id).orElseThrow().caminhoFinalArquivo());
                assertNotNull(resultado.finalizadoEm());

                assertFalse(repository.marcarComoAbandonado(
                                id, tentativas.get(id), "Nova tentativa"));
        }

        @Test
        void naoDeveAbandonarProcessamentoJaFinalizado() {
                Long id = criarProcessamento();

                repository.finalizar(id, tentativas.get(id), StatusProcessamentoArquivo.COMPLETO,
                                1L, 1L, 0L, null, "/processados/dados.csv");

                assertFalse(repository.marcarComoAbandonado(
                                id, tentativas.get(id), "Erro"));
        }

        @Test
        void deveAtualizarCaminhoFinalUmaUnicaVez() {
                Long id = criarProcessamento();

                repository.finalizar(id, tentativas.get(id), StatusProcessamentoArquivo.FALHOU,
                                0L, 0L, 0L, "Falha", null);

                assertTrue(repository.atualizarCaminhoFinalArquivo(
                                id, "/files/erro/dados.csv",
                                StatusProcessamentoArquivo.FALHOU));

                assertFalse(repository.atualizarCaminhoFinalArquivo(
                                id, "/files/erro/outro.csv",
                                StatusProcessamentoArquivo.FALHOU));

                assertEquals("/files/erro/dados.csv",
                                repository.buscarPorId(id).orElseThrow()
                                                .caminhoFinalArquivo());
        }

        @Test
        void naoDeveAtualizarCaminhoComStatusDiferente() {
                Long id = criarProcessamento();

                assertFalse(repository.atualizarCaminhoFinalArquivo(
                                id, "/files/processados/dados.csv",
                                StatusProcessamentoArquivo.COMPLETO));
        }

        @Test
        void deveRetomarProcessamentoQueFalhou() {
                Long id = criarProcessamento();

                repository.finalizar(id, tentativas.get(id), StatusProcessamentoArquivo.FALHOU,
                                5L, 2L, 3L, "Erro anterior",
                                "/files/erro/dados.csv");

                assertTrue(repository.marcarComoEmProcessamento(
                                id, "/files/processamento/dados.csv"));

                var resultado = repository.buscarPorId(id).orElseThrow();

                assertEquals(StatusProcessamentoArquivo.PROCESSANDO,
                                resultado.status());
                assertEquals("/files/processamento/dados.csv",
                                resultado.caminhoArquivo());
                assertNull(resultado.finalizadoEm());
                assertNull(resultado.mensagemErro());
                assertNull(resultado.caminhoFinalArquivo());
        }

        @Test
        void devePermitirAtualizarProcessamentoAindaAtivo() {
                Long id = criarProcessamento();

                assertTrue(repository.marcarComoEmProcessamento(
                                id, "/files/processamento/dados.csv"));

                assertEquals("/files/processamento/dados.csv",
                                repository.buscarPorId(id).orElseThrow()
                                                .caminhoArquivo());
        }

        @Test
        void naoDeveRetomarProcessamentoConcluidoOuAbandonado() {
                Long concluido = criarProcessamento();
                Long abandonado = criarProcessamento();

                repository.finalizar(concluido, tentativas.get(concluido),
                                StatusProcessamentoArquivo.COMPLETO,
                                1L, 1L, 0L, null, "/processados/dados.csv");

                repository.marcarComoAbandonado(
                                abandonado, tentativas.get(abandonado), "Interrompido");

                assertFalse(repository.marcarComoEmProcessamento(
                                concluido, "/processamento/dados.csv"));

                assertFalse(repository.marcarComoEmProcessamento(
                                abandonado, "/processamento/dados.csv"));
        }

        @Test
        void deveListarComPaginacaoEOrdenacaoDecrescente() {
                Long primeiro = criarProcessamento();
                Long segundo = criarProcessamento();
                Long terceiro = criarProcessamento();

                var paginaZero = repository.listarTodos(0, 2);
                var paginaUm = repository.listarTodos(1, 2);

                assertEquals(2, paginaZero.size());
                assertEquals(1, paginaUm.size());
                assertEquals(terceiro, paginaZero.get(0).id());
                assertEquals(segundo, paginaZero.get(1).id());
                assertEquals(primeiro, paginaUm.get(0).id());
                assertEquals(3L, repository.contarTodos());
        }

        @Test
        void deveDesfazerCriacaoQuandoTransacaoFalhar() {
                String hash = novoHash();
                TransactionTemplate transacao = new TransactionTemplate(transactionManager);

                assertThrows(IllegalStateException.class,
                                () -> transacao.execute(status -> {
                                        repository.criar(
                                                        "rollback.csv", "/rollback.csv",
                                                        hash, criarCarga(),
                                                        TipoArquivoCsv.ORIGINAL, UUID.randomUUID(), ID_INSTANCIA);

                                        throw new IllegalStateException("Forçar rollback");
                                }));

                assertFalse(repository.existePorHash(hash));
        }

        @Test
        void naoDeveSobrescreverProcessamentoJaConcluido() {
                Long id = criarProcessamento();

                repository.finalizar(
                                id, tentativas.get(id),
                                StatusProcessamentoArquivo.COMPLETO,
                                100L, 100L, 0L,
                                null,
                                "/files/processados/dados.csv");

                assertThrows(TransicaoStatusInvalidaException.class, () -> repository.finalizar(
                                id, tentativas.get(id),
                                StatusProcessamentoArquivo.FALHOU,
                                100L, 50L, 50L,
                                "Erro de execução atrasada",
                                "/files/erro/dados.csv"));

                var resultado = repository.buscarPorId(id).orElseThrow();

                assertEquals(StatusProcessamentoArquivo.COMPLETO, resultado.status());

                assertEquals(100L, resultado.quantidadeGravada());
                assertNull(resultado.mensagemErro());

                assertEquals("/files/processados/dados.csv", resultado.caminhoFinalArquivo());
        }

        @Test
        void naoDeveFinalizarProcessamentoComTentativaDiferenteDaAtiva() {

                Long id = criarProcessamento();

                UUID tentativaAntiga = tentativas.get(id);
                UUID tentativaAtual = UUID.randomUUID();

                jdbcTemplate.update("""
                                UPDATE file_processing
                                SET active_attempt_id = ?
                                WHERE id = ?
                                """, tentativaAtual, id);

                assertThrows(
                                TransicaoStatusInvalidaException.class,
                                () -> repository.finalizar(
                                                id,
                                                tentativaAntiga,
                                                StatusProcessamentoArquivo.COMPLETO,
                                                100L,
                                                100L,
                                                0L,
                                                null,
                                                "/files/processados/dados.csv"));

                var resultado = repository.buscarPorId(id).orElseThrow();

                assertEquals(
                                StatusProcessamentoArquivo.PROCESSANDO,
                                resultado.status());

                assertEquals(0L, resultado.quantidadeGravada());

                assertNull(resultado.finalizadoEm());

                UUID tentativaPersistida = jdbcTemplate.queryForObject(
                                """
                                                SELECT active_attempt_id
                                                FROM file_processing
                                                WHERE id = ?
                                                """,
                                UUID.class,
                                id);

                assertEquals(tentativaAtual, tentativaPersistida);
        }

        @Test
        void naoDevePermitirDuasTentativasParaMesmoProcessamento() {

                Long id = criarProcessamento();

                assertTrue(repository.marcarComoAbandonado(
                                id, tentativas.get(id), "Processamento interrompido"));
                assertTrue(repository.atualizarCaminhoFinalArquivo(
                                id, "/files/erro/dados.csv", StatusProcessamentoArquivo.ABANDONADO));

                UUID primeiraTentativa = UUID.randomUUID();
                UUID segundaTentativa = UUID.randomUUID();

                assertTrue(repository.reservarTentativa(
                                id,
                                primeiraTentativa, ID_INSTANCIA,
                                "/files/processamento/dados.csv"));

                assertFalse(repository.reservarTentativa(
                                id,
                                segundaTentativa, ID_INSTANCIA,
                                "/files/processamento/dados.csv"));

                UUID tentativaPersistida = jdbcTemplate.queryForObject(
                                """
                                                SELECT active_attempt_id
                                                FROM file_processing
                                                WHERE id = ?
                                                """,
                                UUID.class,
                                id);

                assertEquals(primeiraTentativa, tentativaPersistida);
        }

        @Test
        void naoDeveAbandonarProcessamentoComTentativaDiferenteDaAtiva() {

                Long id = criarProcessamento();

                UUID tentativaAtual = UUID.randomUUID();
                UUID tentativaAntiga = tentativas.get(id);

                jdbcTemplate.update(
                                """
                                                UPDATE file_processing
                                                SET active_attempt_id = ?
                                                WHERE id = ?
                                                """,
                                tentativaAtual,
                                id);

                boolean atualizado = repository.marcarComoAbandonado(
                                id,
                                tentativaAntiga,
                                "Processamento interrompido");

                assertFalse(atualizado);

                var processamento = repository.buscarPorId(id).orElseThrow();

                assertEquals(
                                StatusProcessamentoArquivo.PROCESSANDO,
                                processamento.status());

                assertNull(processamento.finalizadoEm());

                UUID tentativaPersistida = jdbcTemplate.queryForObject(
                                """
                                                SELECT active_attempt_id
                                                FROM file_processing
                                                WHERE id = ?
                                                """,
                                UUID.class,
                                id);

                assertEquals(tentativaAtual, tentativaPersistida);
        }

}
