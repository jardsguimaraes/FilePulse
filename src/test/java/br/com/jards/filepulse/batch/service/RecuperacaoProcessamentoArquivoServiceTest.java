package br.com.jards.filepulse.batch.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.repository.JobRepository;

import br.com.jards.filepulse.batch.config.RecuperacaoProcessamentoArquivoProperties;
import br.com.jards.filepulse.batch.enums.StatusProcessamentoArquivo;
import br.com.jards.filepulse.batch.model.CandidatoProcessamentoAbandonado;
import br.com.jards.filepulse.batch.model.ProcessamentoArquivo;
import br.com.jards.filepulse.batch.repository.InstanciaFilePulseRepository;
import br.com.jards.filepulse.batch.repository.ProcessamentoArquivoRepository;
import br.com.jards.filepulse.watcher.config.ArmazenamentoArquivoProperties;
import br.com.jards.filepulse.watcher.enums.MotivoRejeicaoArquivo;
import br.com.jards.filepulse.watcher.service.RejeicaoArquivoService;

@ExtendWith(MockitoExtension.class)
class RecuperacaoProcessamentoArquivoServiceTest {

        private static final UUID ID_TENTATIVA = UUID.randomUUID();
        private static final UUID ID_INSTANCIA = UUID.randomUUID();

        private Path diretorioProcessamento;
        private Path diretorioErro;

        @Mock
        private ProcessamentoArquivoRepository processamentoArquivoRepository;

        @Mock
        private RecuperacaoProcessamentoArquivoProperties propriedadesRecuperacao;

        @Mock
        private MovimentacaoArquivoService movimentacaoArquivoService;

        @Mock
        private ArmazenamentoArquivoProperties propriedadesArmazenamento;

        @Mock
        private HashArquivoService hashArquivoService;

        @Mock
        private RejeicaoArquivoService rejeicaoArquivoService;

        @Mock
        private JobRepository jobRepository;

        @Mock
        private JobExplorer jobExplorer;

        @Mock
        private ControleExecucaoJobService controleExecucaoJobService;

        @Mock
        private InstanciaFilePulseRepository instanciaFilePulseRepository;

        @Mock
        private IdentidadeInstanciaService identidadeInstanciaService;

        @InjectMocks
        private RecuperacaoProcessamentoArquivoService service;

        @TempDir
        Path diretorioTemporario;

        @BeforeEach
        void configurarDiretorios() throws IOException {
                diretorioProcessamento = Files.createDirectories(
                                diretorioTemporario.resolve("processamento"));

                diretorioErro = Files.createDirectories(
                                diretorioTemporario.resolve("erro"));
        }

        @Test
        void naoDeveMarcarComoAbandonadoQuandoExecucaoBatchEstaAtiva()
                        throws IOException {

                Path arquivo = Files.createFile(
                                diretorioTemporario.resolve("dados.csv"));

                var candidato = criarCandidato(1L, arquivo);

                var processamento = criarProcessamento(
                                1L,
                                arquivo,
                                StatusProcessamentoArquivo.PROCESSANDO);

                when(propriedadesRecuperacao.getAbandonedAfterMinutes())
                                .thenReturn(30L);

                when(processamentoArquivoRepository.buscarCandidatosAbandonados(
                                any(LocalDateTime.class)))
                                .thenReturn(List.of(candidato));

                when(instanciaFilePulseRepository.buscarPorId(ID_INSTANCIA))
                                .thenReturn(Optional.empty());

                when(processamentoArquivoRepository.buscarPorId(1L))
                                .thenReturn(Optional.of(processamento));

                when(hashArquivoService.calcular(arquivo))
                                .thenReturn("hash-teste");

                configurarDiretorioProcessamento();

                var parametrosIdentificacao = new JobParametersBuilder()
                                .addLong("fileProcessingId", 1L)
                                .toJobParameters();

                var parametrosExecucao = new JobParametersBuilder()
                                .addLong("fileProcessingId", 1L)
                                .addString(
                                                "attemptId",
                                                ID_TENTATIVA.toString(),
                                                false)
                                .toJobParameters();

                JobInstance instanciaJob = new JobInstance(
                                1L,
                                "fileProcessingJob");

                JobExecution execucaoJob = new JobExecution(
                                instanciaJob,
                                1L,
                                parametrosExecucao);

                execucaoJob.setStatus(BatchStatus.STARTED);

                when(jobRepository.getJobInstance(
                                "fileProcessingJob",
                                parametrosIdentificacao))
                                .thenReturn(instanciaJob);

                when(jobExplorer.getJobExecutions(instanciaJob))
                                .thenReturn(List.of(execucaoJob));

                service.recuperar();

                verify(jobRepository).getJobInstance(
                                "fileProcessingJob",
                                parametrosIdentificacao);

                verify(jobExplorer).getJobExecutions(instanciaJob);

                verify(processamentoArquivoRepository, never())
                                .marcarComoAbandonado(
                                                anyLong(),
                                                any(UUID.class),
                                                anyString());

                verify(movimentacaoArquivoService, never())
                                .moverParaErro(any(Path.class));

                verify(processamentoArquivoRepository, never())
                                .atualizarCaminhoFinalArquivo(
                                                anyLong(),
                                                anyString(),
                                                any(StatusProcessamentoArquivo.class));
        }

        @Test
        void naoDeveMarcarAbandonoQuandoNaoExistemCandidatos() {

                when(propriedadesRecuperacao.getAbandonedAfterMinutes())
                                .thenReturn(30L);

                when(processamentoArquivoRepository.buscarCandidatosAbandonados(
                                any(LocalDateTime.class)))
                                .thenReturn(List.of());

                configurarDiretorioProcessamento();

                assertDoesNotThrow(() -> service.recuperar());

                verify(processamentoArquivoRepository, never())
                                .marcarComoAbandonado(
                                                anyLong(),
                                                any(UUID.class),
                                                anyString());
        }

        @Test
        void naoDeveMarcarComoAbandonadoQuandoArquivoNaoExiste() {

                var candidato = criarCandidato(
                                1L,
                                diretorioTemporario.resolve("inexistente.csv"));

                when(propriedadesRecuperacao.getAbandonedAfterMinutes())
                                .thenReturn(30L);

                when(processamentoArquivoRepository.buscarCandidatosAbandonados(
                                any(LocalDateTime.class)))
                                .thenReturn(List.of(candidato));

                when(instanciaFilePulseRepository.buscarPorId(ID_INSTANCIA))
                                .thenReturn(Optional.empty());

                configurarDiretorioProcessamento();

                service.recuperar();

                verify(processamentoArquivoRepository, never())
                                .marcarComoAbandonado(
                                                anyLong(),
                                                any(UUID.class),
                                                anyString());

                verify(movimentacaoArquivoService, never())
                                .moverParaErro(any(Path.class));
        }

        @Test
        void deveMarcarComoAbandonadoQuandoArquivoExiste()
                        throws IOException {

                Path arquivo = Files.createFile(
                                diretorioTemporario.resolve("dados.csv"));

                Path arquivoErro = diretorioErro.resolve("dados.csv");

                var candidato = criarCandidato(1L, arquivo);

                var processamento = criarProcessamento(
                                1L, arquivo, StatusProcessamentoArquivo.PROCESSANDO);

                when(propriedadesRecuperacao.getAbandonedAfterMinutes())
                                .thenReturn(30L);

                when(processamentoArquivoRepository.buscarCandidatosAbandonados(
                                any(LocalDateTime.class)))
                                .thenReturn(List.of(candidato));

                when(instanciaFilePulseRepository.buscarPorId(ID_INSTANCIA))
                                .thenReturn(Optional.empty());

                when(processamentoArquivoRepository.buscarPorId(1L))
                                .thenReturn(Optional.of(processamento));

                when(hashArquivoService.calcular(arquivo))
                                .thenReturn("hash-teste");

                configurarDiretorioProcessamento();

                when(propriedadesArmazenamento.getDiretorioErro())
                                .thenReturn(diretorioErro.toString());

                when(processamentoArquivoRepository.marcarComoAbandonado(
                                eq(1L), eq(ID_TENTATIVA), anyString()))
                                .thenReturn(true);

                when(movimentacaoArquivoService.moverParaErro(arquivo))
                                .thenReturn(arquivoErro);

                when(processamentoArquivoRepository.atualizarCaminhoFinalArquivo(
                                1L,
                                arquivoErro.toString(),
                                StatusProcessamentoArquivo.ABANDONADO))
                                .thenReturn(true);

                service.recuperar();

                var ordem = inOrder(
                                processamentoArquivoRepository,
                                movimentacaoArquivoService);

                ordem.verify(processamentoArquivoRepository)
                                .marcarComoAbandonado(
                                                eq(1L),
                                                eq(ID_TENTATIVA),
                                                anyString());

                ordem.verify(movimentacaoArquivoService)
                                .moverParaErro(arquivo);

                ordem.verify(processamentoArquivoRepository)
                                .atualizarCaminhoFinalArquivo(
                                                1L,
                                                arquivoErro.toString(),
                                                StatusProcessamentoArquivo.ABANDONADO);
        }

        @Test
        void deveIdentificarQuandoMarcacaoDeAbandonoForRecusada()
                        throws IOException {

                Path arquivo = Files.createFile(
                                diretorioTemporario.resolve("dados.csv"));

                var candidato = criarCandidato(1L, arquivo);

                var processamento = criarProcessamento(
                                1L, arquivo, StatusProcessamentoArquivo.PROCESSANDO);

                when(propriedadesRecuperacao.getAbandonedAfterMinutes())
                                .thenReturn(30L);

                when(processamentoArquivoRepository.buscarCandidatosAbandonados(
                                any(LocalDateTime.class)))
                                .thenReturn(List.of(candidato));

                when(instanciaFilePulseRepository.buscarPorId(ID_INSTANCIA))
                                .thenReturn(Optional.empty());

                when(processamentoArquivoRepository.buscarPorId(1L))
                                .thenReturn(Optional.of(processamento));

                when(hashArquivoService.calcular(arquivo))
                                .thenReturn("hash-teste");

                configurarDiretorioProcessamento();

                when(processamentoArquivoRepository.marcarComoAbandonado(
                                eq(1L), eq(ID_TENTATIVA), anyString()))
                                .thenReturn(false);

                service.recuperar();

                verify(processamentoArquivoRepository)
                                .marcarComoAbandonado(
                                                eq(1L),
                                                eq(ID_TENTATIVA),
                                                anyString());

                verify(movimentacaoArquivoService, never())
                                .moverParaErro(any(Path.class));

                verify(processamentoArquivoRepository, never())
                                .atualizarCaminhoFinalArquivo(
                                                anyLong(),
                                                anyString(),
                                                any(StatusProcessamentoArquivo.class));
        }

        @Test
        void deveAuditarArquivoOrfaoDuplicado() throws IOException {
                Path arquivo = Files.createFile(
                                diretorioProcessamento.resolve("dados.csv"));

                Path arquivoErro = diretorioTemporario.resolve("erro.csv");

                configurarDiretorioProcessamento();

                when(processamentoArquivoRepository.buscarPorCaminhoArquivo(
                                arquivo.toString())).thenReturn(Optional.empty());

                when(hashArquivoService.calcular(arquivo)).thenReturn("hash-duplicado");

                when(processamentoArquivoRepository.existePorHash("hash-duplicado"))
                                .thenReturn(true);

                when(movimentacaoArquivoService.moverParaErro(arquivo)).thenReturn(arquivoErro);

                service.recuperar();

                verify(rejeicaoArquivoService).auditar(
                                eq(arquivoErro),
                                eq("hash-duplicado"),
                                eq(MotivoRejeicaoArquivo.ARQUIVO_ORFAO_DUPLICADO),
                                anyString());
        }

        @Test
        void deveAuditarArquivoOrfaoSemRegistro() throws IOException {
                Path arquivo = Files.createFile(
                                diretorioProcessamento.resolve("dados.csv"));

                Path arquivoErro = diretorioTemporario.resolve("erro.csv");

                configurarDiretorioProcessamento();

                when(processamentoArquivoRepository.buscarPorCaminhoArquivo(
                                arquivo.toString())).thenReturn(Optional.empty());

                when(hashArquivoService.calcular(arquivo)).thenReturn("hash-novo");

                when(processamentoArquivoRepository.existePorHash("hash-novo"))
                                .thenReturn(false);

                when(movimentacaoArquivoService.moverParaErro(arquivo)).thenReturn(arquivoErro);

                service.recuperar();

                verify(rejeicaoArquivoService).auditar(
                                eq(arquivoErro),
                                eq("hash-novo"),
                                eq(MotivoRejeicaoArquivo.ARQUIVO_ORFAO_PROCESSAMENTO),
                                anyString());
        }

        @ParameterizedTest
        @EnumSource(value = StatusProcessamentoArquivo.class, names = { "COMPLETO", "FALHOU", "ABANDONADO" })
        void deveReconciliarProcessamentoFinalizado(
                        StatusProcessamentoArquivo status) throws IOException {

                Path arquivo = Files.createFile(
                                diretorioProcessamento.resolve("dados.csv"));

                Path destino = diretorioTemporario.resolve("destino.csv");

                var processamento = criarProcessamento(1L, arquivo, status);

                configurarDiretorioProcessamento();

                when(processamentoArquivoRepository.buscarPorCaminhoArquivo(
                                arquivo.toString())).thenReturn(Optional.of(processamento));

                if (status == StatusProcessamentoArquivo.COMPLETO) {
                        when(movimentacaoArquivoService.moverParaProcessados(arquivo)).thenReturn(destino);
                } else {
                        when(movimentacaoArquivoService.moverParaErro(arquivo)).thenReturn(destino);
                }

                service.recuperar();

                verify(processamentoArquivoRepository)
                                .atualizarCaminhoFinalArquivo(1L, destino.toString(), status);
        }

        @Test
        void deveReconciliarProcessamentoCompletoComFalhas()
                        throws IOException {

                Path arquivo = Files.createFile(
                                diretorioProcessamento.resolve("dados.csv"));

                Path destino = diretorioTemporario
                                .resolve("processados")
                                .resolve("dados.csv");

                var processamento = criarProcessamento(
                                1L,
                                arquivo,
                                StatusProcessamentoArquivo.COMPLETO_COM_FALHAS);

                configurarDiretorioProcessamento();

                when(processamentoArquivoRepository.buscarPorCaminhoArquivo(
                                arquivo.toString()))
                                .thenReturn(Optional.of(processamento));

                when(movimentacaoArquivoService.moverParaProcessados(arquivo))
                                .thenReturn(destino);

                service.recuperar();

                verify(movimentacaoArquivoService)
                                .moverParaProcessados(arquivo);

                verify(processamentoArquivoRepository)
                                .atualizarCaminhoFinalArquivo(
                                                1L,
                                                destino.toString(),
                                                StatusProcessamentoArquivo.COMPLETO_COM_FALHAS);

                verify(movimentacaoArquivoService, never())
                                .moverParaErro(any(Path.class));
        }

        private void configurarDiretorioProcessamento() {
                when(propriedadesArmazenamento.getDiretorioProcessamento())
                                .thenReturn(diretorioProcessamento.toString());
        }

        private ProcessamentoArquivo criarProcessamento(
                        Long id,
                        Path arquivo,
                        StatusProcessamentoArquivo status) {

                return new ProcessamentoArquivo(
                                id,
                                arquivo.getFileName().toString(),
                                arquivo.toString(),
                                null,
                                "hash-teste",
                                status,
                                0L,
                                0L,
                                0L,
                                LocalDateTime.now().minusHours(2),
                                null,
                                null);
        }

        private CandidatoProcessamentoAbandonado criarCandidato(
                        Long id,
                        Path arquivo) {

                return new CandidatoProcessamentoAbandonado(
                                id,
                                ID_TENTATIVA,
                                arquivo,
                                null,
                                LocalDateTime.now().minusHours(2),
                                ID_INSTANCIA);
        }

}
