
package br.com.jards.filepulse.batch.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRestartException;

import br.com.jards.filepulse.batch.enums.StatusProcessamentoArquivo;
import br.com.jards.filepulse.batch.exception.InicializacaoJobException;
import br.com.jards.filepulse.batch.model.ProcessamentoArquivo;
import br.com.jards.filepulse.batch.reader.LeitorMetadadosArquivoCsv;
import br.com.jards.filepulse.batch.repository.ProcessamentoArquivoRepository;

@ExtendWith(MockitoExtension.class)
public class JobServiceTest {

        private static final Long ID_PROCESSAMENTO = 42L;
        private static final Long ID_CARGA_LOGICA = 10L;
        private static final UUID ID_INSTANCIA = UUID.randomUUID();

        @TempDir
        private Path diretorioTemporario;

        @Mock
        private JobLauncher jobLauncher;

        @Mock
        private Job fileProcessJob;

        @Mock
        private ProcessamentoArquivoRepository fileProcessingRepository;

        @Mock
        private MovimentacaoArquivoService fileMovementService;

        @Mock
        private CargaLogicaService cargaLogicaService;

        @Mock
        private LeitorMetadadosArquivoCsv leitorMetadadosArquivoCsv;

        @Mock
        private ControleExecucaoJobService controleExecucaoJobService;

        @Mock
        private IdentidadeInstanciaService identidadeInstanciaService;

        @Mock
        private MonitoramentoInstanciaService monitoramentoInstanciaService;

        @InjectMocks
        private JobService jobService;

        @BeforeEach
        void configurar() {

                when(monitoramentoInstanciaService.instanciaAutorizada())
                                .thenReturn(true);
        }

        @Test
        void shouldNotRestartCompletedProcessing() {

                var processing = new ProcessamentoArquivo(
                                ID_PROCESSAMENTO,
                                "clientes.csv",
                                "./files/processamento/clientes.csv",
                                "./files/processados/clientes.csv",
                                "hash-teste",
                                StatusProcessamentoArquivo.COMPLETO,
                                40L,
                                40L,
                                0L,
                                LocalDateTime.now(),
                                LocalDateTime.now(),
                                null);

                when(fileProcessingRepository.buscarPorId(ID_PROCESSAMENTO))
                                .thenReturn(Optional.of(processing));

                var exception = assertThrows(
                                IllegalArgumentException.class,
                                () -> jobService.reiniciar(ID_PROCESSAMENTO));

                assertEquals(
                                "Apenas processamentos com status FALHOU podem ser reiniciados.",
                                exception.getMessage());

                verifyNoInteractions(jobLauncher);
                verifyNoInteractions(fileMovementService);
                verifyNoInteractions(controleExecucaoJobService);
        }

        @Test
        void shouldRestartFailedProcessing() throws Exception {

                Path errorFile = criarArquivoErro();

                Path processingFile = diretorioTemporario
                                .resolve("processamento/clientes.csv");

                configurarReinicio(errorFile, processingFile);

                jobService.reiniciar(ID_PROCESSAMENTO);

                verify(fileMovementService)
                                .moverParaProcessamento(errorFile);

                var tentativaCaptor = ArgumentCaptor.forClass(UUID.class);

                verify(cargaLogicaService).reservarTentativaReinicio(
                                eq(ID_CARGA_LOGICA),
                                eq(ID_PROCESSAMENTO),
                                tentativaCaptor.capture(),
                                eq(ID_INSTANCIA),
                                eq(errorFile.toString()));

                UUID idTentativa = tentativaCaptor.getValue();

                verify(controleExecucaoJobService)
                                .iniciarPreparacao(idTentativa);

                verify(fileProcessingRepository)
                                .atualizarCaminhoTentativaAtiva(
                                                ID_PROCESSAMENTO,
                                                idTentativa,
                                                processingFile.toString());

                var parametersCaptor = ArgumentCaptor.forClass(JobParameters.class);

                verify(jobLauncher).run(
                                eq(fileProcessJob),
                                parametersCaptor.capture());

                var parameters = parametersCaptor.getValue();

                assertEquals(
                                ID_PROCESSAMENTO,
                                parameters.getLong("fileProcessingId"));

                assertEquals(
                                processingFile.toString(),
                                parameters.getString("filePath"));

                assertEquals(
                                ID_CARGA_LOGICA,
                                parameters.getLong("logicalLoadId"));

                assertEquals(
                                idTentativa.toString(),
                                parameters.getString("attemptId"));

                var identifyingParameters = parameters.getIdentifyingParameters();

                assertTrue(identifyingParameters.containsKey("fileProcessingId"));
                assertFalse(identifyingParameters.containsKey("filePath"));
                assertFalse(identifyingParameters.containsKey("logicalLoadId"));
                assertFalse(identifyingParameters.containsKey("attemptId"));
                assertFalse(identifyingParameters.containsKey("timestamp"));

                verify(fileMovementService, never())
                                .moverParaErro(any(Path.class));

                verify(controleExecucaoJobService, never())
                                .finalizar(any(UUID.class));
        }

        @Test
        void shouldMoveFileBackToErrorWhenRestartCannotBeStarted()
                        throws Exception {

                Path errorFile = criarArquivoErro();

                Path processingFile = diretorioTemporario
                                .resolve("processamento/clientes.csv");

                configurarReinicio(errorFile, processingFile);

                when(jobLauncher.run(
                                eq(fileProcessJob),
                                any(JobParameters.class)))
                                .thenThrow(new JobRestartException(
                                                "Restart recusado para teste"));

                when(fileMovementService.moverParaErro(processingFile))
                                .thenReturn(errorFile);

                when(fileProcessingRepository.cancelarReservaTentativa(
                                eq(ID_PROCESSAMENTO),
                                any(UUID.class),
                                eq(errorFile.toString()),
                                anyString()))
                                .thenReturn(true);

                var exception = assertThrows(
                                InicializacaoJobException.class,
                                () -> jobService.reiniciar(ID_PROCESSAMENTO));

                assertInstanceOf(
                                JobRestartException.class,
                                exception.getCause());

                var tentativaCaptor = ArgumentCaptor.forClass(UUID.class);

                verify(cargaLogicaService).reservarTentativaReinicio(
                                eq(ID_CARGA_LOGICA),
                                eq(ID_PROCESSAMENTO),
                                tentativaCaptor.capture(),
                                eq(ID_INSTANCIA),
                                eq(errorFile.toString()));

                UUID idTentativa = tentativaCaptor.getValue();

                verify(fileMovementService)
                                .moverParaProcessamento(errorFile);

                verify(fileMovementService)
                                .moverParaErro(processingFile);

                verify(fileProcessingRepository)
                                .cancelarReservaTentativa(
                                                eq(ID_PROCESSAMENTO),
                                                eq(idTentativa),
                                                eq(errorFile.toString()),
                                                contains("Restart recusado para teste"));

                verify(controleExecucaoJobService)
                                .finalizar(idTentativa);
        }

        private Path criarArquivoErro() throws Exception {

                Path diretorioErro = Files.createDirectories(
                                diretorioTemporario.resolve("erro"));

                return Files.writeString(
                                diretorioErro.resolve("clientes.csv"),
                                "registro-teste");
        }

        private void configurarReinicio(
                        Path errorFile,
                        Path processingFile) {

                var processing = new ProcessamentoArquivo(
                                ID_PROCESSAMENTO,
                                "clientes.csv",
                                processingFile.toString(),
                                errorFile.toString(),
                                "hash-teste",
                                StatusProcessamentoArquivo.FALHOU,
                                30L,
                                30L,
                                0L,
                                LocalDateTime.now(),
                                LocalDateTime.now(),
                                "Falha controlada");

                when(fileProcessingRepository.buscarPorId(ID_PROCESSAMENTO))
                                .thenReturn(Optional.of(processing));

                when(fileProcessingRepository.buscarIdCargaLogica(ID_PROCESSAMENTO))
                                .thenReturn(ID_CARGA_LOGICA);

                when(identidadeInstanciaService.obterIdInstancia())
                                .thenReturn(ID_INSTANCIA);

                when(controleExecucaoJobService.iniciarPreparacao(any(UUID.class)))
                                .thenReturn(true);

                when(cargaLogicaService.reservarTentativaReinicio(
                                eq(ID_CARGA_LOGICA),
                                eq(ID_PROCESSAMENTO),
                                any(UUID.class),
                                eq(ID_INSTANCIA),
                                eq(errorFile.toString())))
                                .thenReturn(true);

                when(fileMovementService.moverParaProcessamento(errorFile))
                                .thenReturn(processingFile);

                when(fileProcessingRepository.atualizarCaminhoTentativaAtiva(
                                eq(ID_PROCESSAMENTO),
                                any(UUID.class),
                                eq(processingFile.toString())))
                                .thenReturn(true);
        }
}
