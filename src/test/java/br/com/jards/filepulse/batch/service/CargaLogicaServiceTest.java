package br.com.jards.filepulse.batch.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import br.com.jards.filepulse.batch.enums.StatusCargaLogica;
import br.com.jards.filepulse.batch.enums.TipoArquivoCsv;
import br.com.jards.filepulse.batch.model.CargaLogica;
import br.com.jards.filepulse.batch.model.MetadadosArquivoCsv;
import br.com.jards.filepulse.batch.repository.CargaLogicaRepository;
import br.com.jards.filepulse.batch.repository.ProcessamentoArquivoRepository;
import br.com.jards.filepulse.watcher.config.ArmazenamentoArquivoProperties;

class CargaLogicaServiceTest {

        private static final String ID_CARGA = "CAIXA-20261110-000001";
        private static final UUID ID_INSTANCIA = UUID.fromString("11111111-1111-1111-1111-111111111111");

        private static final long TOTAL_REGISTROS = 100000L;

        private CargaLogicaRepository repository;
        private ProcessamentoArquivoRepository processamentoArquivoRepository;
        private ArmazenamentoArquivoProperties armazenamentoArquivoProperties;
        private CargaLogicaService service;

        private IdentidadeInstanciaService identidadeInstanciaService;

        @BeforeEach
        void configurar() {
                repository = mock(CargaLogicaRepository.class);
                armazenamentoArquivoProperties = mock(ArmazenamentoArquivoProperties.class);
                processamentoArquivoRepository = mock(ProcessamentoArquivoRepository.class);
                identidadeInstanciaService = mock(IdentidadeInstanciaService.class);
                when(identidadeInstanciaService.obterIdInstancia())
                                .thenReturn(ID_INSTANCIA);

                service = new CargaLogicaService(
                                repository,
                                armazenamentoArquivoProperties,
                                processamentoArquivoRepository,
                                identidadeInstanciaService);
        }

        @Test
        void deveCriarCargaOriginalQuandoNaoExiste() {

                var metadados = metadados(TipoArquivoCsv.ORIGINAL);
                var cargaCriada = carga(StatusCargaLogica.INCOMPLETA);

                when(repository.buscarPorId(ID_CARGA))
                                .thenReturn(Optional.empty());

                when(repository.criar(ID_CARGA, TOTAL_REGISTROS))
                                .thenReturn(cargaCriada);

                CargaLogica resultado = service.prepararCarga(metadados);

                assertEquals(cargaCriada, resultado);

                verify(repository).criar(ID_CARGA, TOTAL_REGISTROS);
        }

        @Test
        void deveRejeitarCargaOriginalDuplicada() {

                when(repository.buscarPorId(ID_CARGA))
                                .thenReturn(Optional.of(
                                                carga(StatusCargaLogica.INCOMPLETA)));

                assertThrows(IllegalArgumentException.class,
                                () -> service.prepararCarga(metadados(TipoArquivoCsv.ORIGINAL)));

                verify(repository, never()).criar(anyString(), anyLong());
        }

        @Test
        void deveRejeitarComplementarSemCargaOriginal() {

                when(repository.buscarPorId(ID_CARGA)).thenReturn(Optional.empty());

                assertThrows(
                                IllegalArgumentException.class,
                                () -> service.prepararCarga(metadados(TipoArquivoCsv.COMPLEMENTAR)));

                verify(repository, never()).criar(anyString(), anyLong());
        }

        @Test
        void deveRejeitarComplementarComCargaConcluida() {

                when(repository.buscarPorId(ID_CARGA))
                                .thenReturn(Optional.of(carga(StatusCargaLogica.CONCLUIDA)));

                IllegalArgumentException erro = assertThrows(
                                IllegalArgumentException.class,
                                () -> service.prepararCarga(metadados(TipoArquivoCsv.COMPLEMENTAR)));

                assertTrue(erro.getMessage().contains("não está disponível para complementação"));
        }

        @Test
        void deveRejeitarComplementarComTotalDivergente() {

                when(repository.buscarPorId(ID_CARGA))
                                .thenReturn(Optional.of(carga(StatusCargaLogica.INCOMPLETA)));

                var metadados = new MetadadosArquivoCsv(
                                ID_CARGA,
                                TipoArquivoCsv.COMPLEMENTAR,
                                90000L);

                IllegalArgumentException erro = assertThrows(
                                IllegalArgumentException.class,
                                () -> service.prepararCarga(metadados));

                assertTrue(erro.getMessage().contains("Total de registros divergente"));
        }

        @Test
        void deveReutilizarCargaIncompletaParaComplementar() {

                var cargaExistente = carga(StatusCargaLogica.INCOMPLETA);

                when(repository.buscarPorId(ID_CARGA))
                                .thenReturn(Optional.of(cargaExistente));

                CargaLogica resultado = service.prepararCarga(metadados(TipoArquivoCsv.COMPLEMENTAR));

                assertEquals(cargaExistente, resultado);

                verify(repository, never()).criar(anyString(), anyLong());
        }

        @Test
        void deveRejeitarMetadadosNulos() {

                NullPointerException erro = assertThrows(
                                NullPointerException.class,
                                () -> service.prepararCarga(null));

                assertEquals("Os metadados do arquivo são obrigatórios", erro.getMessage());

                verifyNoInteractions(repository);
        }

        @Test
        void deveBloquearCargaAntesDeReservarComplementar() {

                var metadados = metadados(TipoArquivoCsv.COMPLEMENTAR);
                var cargaExistente = carga(StatusCargaLogica.INCOMPLETA);
                var arquivo = Path.of("complementar.csv");
                var hashArquivo = "hash-teste";

                when(repository.buscarPorId(ID_CARGA))
                                .thenReturn(Optional.of(cargaExistente));

                when(processamentoArquivoRepository.criar(
                                anyString(),
                                anyString(),
                                anyString(),
                                anyLong(),
                                any(TipoArquivoCsv.class),
                                any(UUID.class),
                                any(UUID.class)))
                                .thenReturn(20L);

                var resultado = service.prepararCargaEReservarProcessamento(
                                metadados,
                                arquivo,
                                hashArquivo);

                var ordem = inOrder(repository, processamentoArquivoRepository);

                ordem.verify(repository)
                                .bloquearCarga(cargaExistente.id());

                ordem.verify(processamentoArquivoRepository).criar(
                                eq(arquivo.getFileName().toString()),
                                eq(arquivo.toString()),
                                eq(hashArquivo),
                                eq(cargaExistente.id()),
                                eq(TipoArquivoCsv.COMPLEMENTAR),
                                eq(resultado.idTentativa()),
                                eq(ID_INSTANCIA));

                assertEquals(20L, resultado.idProcessamentoArquivo());
                assertEquals(cargaExistente.id(), resultado.idCargaLogica());
                assertNotNull(resultado.idTentativa());
        }

        @Test
        void deveRejeitarOriginalQuandoCargaJaConcluida() {
                when(repository.buscarPorId(ID_CARGA))
                                .thenReturn(Optional.of(
                                                carga(StatusCargaLogica.CONCLUIDA)));

                assertThrows(IllegalArgumentException.class,
                                () -> service.prepararCarga(
                                                metadados(TipoArquivoCsv.ORIGINAL)));

                verify(repository, never()).criar(anyString(), anyLong());
        }

        @Test
        void deveCriarCargaOriginalEReservarProcessamento() {

                var arquivo = Path.of("original.csv");
                var cargaCriada = carga(StatusCargaLogica.INCOMPLETA);

                when(repository.buscarPorId(ID_CARGA))
                                .thenReturn(Optional.empty());

                when(repository.criar(ID_CARGA, TOTAL_REGISTROS))
                                .thenReturn(cargaCriada);

                when(processamentoArquivoRepository.criar(
                                anyString(),
                                anyString(),
                                anyString(),
                                anyLong(),
                                any(TipoArquivoCsv.class),
                                any(UUID.class),
                                any(UUID.class)))
                                .thenReturn(20L);

                var resultado = service.prepararCargaEReservarProcessamento(
                                metadados(TipoArquivoCsv.ORIGINAL),
                                arquivo,
                                "hash-original");

                var ordem = inOrder(repository, processamentoArquivoRepository);

                ordem.verify(repository)
                                .criar(ID_CARGA, TOTAL_REGISTROS);

                ordem.verify(processamentoArquivoRepository).criar(
                                eq("original.csv"),
                                eq(arquivo.toString()),
                                eq("hash-original"),
                                eq(10L),
                                eq(TipoArquivoCsv.ORIGINAL),
                                eq(resultado.idTentativa()),
                                eq(ID_INSTANCIA));

                assertEquals(20L, resultado.idProcessamentoArquivo());
                assertEquals(10L, resultado.idCargaLogica());
                assertNotNull(resultado.idTentativa());
        }

        @Test
        void deveRejeitarReservaComplementarSemCargaExistente() {
                when(repository.buscarPorId(ID_CARGA))
                                .thenReturn(Optional.empty());

                assertThrows(IllegalArgumentException.class,
                                () -> service.prepararCargaEReservarProcessamento(
                                                metadados(TipoArquivoCsv.COMPLEMENTAR),
                                                Path.of("complementar.csv"),
                                                "hash"));

                verifyNoInteractions(processamentoArquivoRepository);
                verify(repository, never()).bloquearCarga(anyLong());
        }

        @Test
        void deveRejeitarReservaDeCargaConcluida() {
                when(repository.buscarPorId(ID_CARGA))
                                .thenReturn(Optional.of(
                                                carga(StatusCargaLogica.CONCLUIDA)));

                assertThrows(IllegalArgumentException.class,
                                () -> service.prepararCargaEReservarProcessamento(
                                                metadados(TipoArquivoCsv.COMPLEMENTAR),
                                                Path.of("complementar.csv"),
                                                "hash"));

                verifyNoInteractions(processamentoArquivoRepository);
        }

        @Test
        void deveRejeitarReservaComTotalDivergente() {
                when(repository.buscarPorId(ID_CARGA))
                                .thenReturn(Optional.of(
                                                carga(StatusCargaLogica.INCOMPLETA)));

                var metadados = new MetadadosArquivoCsv(
                                ID_CARGA,
                                TipoArquivoCsv.COMPLEMENTAR,
                                90000L);

                assertThrows(IllegalArgumentException.class,
                                () -> service.prepararCargaEReservarProcessamento(
                                                metadados,
                                                Path.of("complementar.csv"),
                                                "hash"));

                verifyNoInteractions(processamentoArquivoRepository);
        }

        @Test
        void deveConcluirCargaQuandoRepositoryConfirmarConclusao() {
                when(repository.concluirSeCompleta(10L))
                                .thenReturn(true);

                boolean resultado = service.conciliarCarga(10L);

                assertTrue(resultado);

                var ordem = inOrder(repository);
                ordem.verify(repository).bloquearCarga(10L);
                ordem.verify(repository).concluirSeCompleta(10L);
        }

        @Test
        void deveManterCargaIncompletaQuandoNaoAtenderCriterios() {
                when(repository.concluirSeCompleta(10L))
                                .thenReturn(false);

                boolean resultado = service.conciliarCarga(10L);

                assertFalse(resultado);
                verify(repository).bloquearCarga(10L);
                verify(repository).concluirSeCompleta(10L);
        }

        @Test
        void deveRejeitarConciliacaoSemId() {
                assertThrows(NullPointerException.class,
                                () -> service.conciliarCarga(null));

                verifyNoInteractions(repository);
        }

        @Test
        void deveRejeitarReservaComMetadadosNulos() {
                assertThrows(NullPointerException.class,
                                () -> service.prepararCargaEReservarProcessamento(
                                                null,
                                                Path.of("arquivo.csv"),
                                                "hash"));

                verifyNoInteractions(repository, processamentoArquivoRepository);
        }

        @Test
        void deveRejeitarReservaComArquivoNulo() {
                assertThrows(NullPointerException.class,
                                () -> service.prepararCargaEReservarProcessamento(
                                                metadados(TipoArquivoCsv.ORIGINAL),
                                                null,
                                                "hash"));

                verifyNoInteractions(repository, processamentoArquivoRepository);
        }

        @Test
        void deveRejeitarReservaComHashNulo() {
                assertThrows(NullPointerException.class,
                                () -> service.prepararCargaEReservarProcessamento(
                                                metadados(TipoArquivoCsv.ORIGINAL),
                                                Path.of("arquivo.csv"),
                                                null));

                verifyNoInteractions(repository, processamentoArquivoRepository);
        }

        private CargaLogica carga(StatusCargaLogica status) {
                return new CargaLogica(
                                10L,
                                ID_CARGA,
                                TOTAL_REGISTROS,
                                status);
        }

        private MetadadosArquivoCsv metadados(TipoArquivoCsv tipoArquivo) {
                return new MetadadosArquivoCsv(
                                ID_CARGA,
                                tipoArquivo,
                                TOTAL_REGISTROS);
        }

        @Test
        void deveReservarTentativaReinicioQuandoCargaIncompleta() {

                UUID idTentativa = UUID.randomUUID();
                String caminhoArquivo = "./files/erro/clientes.csv";

                when(repository.buscarPorId(10L))
                                .thenReturn(Optional.of(
                                                carga(StatusCargaLogica.INCOMPLETA)));

                when(processamentoArquivoRepository.buscarIdCargaLogica(42L))
                                .thenReturn(10L);

                when(processamentoArquivoRepository.reservarTentativa(
                                42L,
                                idTentativa,
                                ID_INSTANCIA,
                                caminhoArquivo))
                                .thenReturn(true);

                boolean resultado = service.reservarTentativaReinicio(
                                10L,
                                42L,
                                idTentativa,
                                ID_INSTANCIA,
                                caminhoArquivo);

                assertTrue(resultado);

                var ordem = inOrder(
                                repository,
                                processamentoArquivoRepository);

                ordem.verify(repository).bloquearCarga(10L);

                ordem.verify(repository).buscarPorId(10L);

                ordem.verify(processamentoArquivoRepository)
                                .buscarIdCargaLogica(42L);

                ordem.verify(processamentoArquivoRepository)
                                .reservarTentativa(
                                                42L,
                                                idTentativa,
                                                ID_INSTANCIA,
                                                caminhoArquivo);
        }

        @Test
        void deveImpedirReinicioQuandoCargaConcluida() {

                when(repository.buscarPorId(10L))
                                .thenReturn(Optional.of(
                                                carga(StatusCargaLogica.CONCLUIDA)));

                var exception = assertThrows(
                                IllegalStateException.class,
                                () -> service.reservarTentativaReinicio(
                                                10L,
                                                42L,
                                                UUID.randomUUID(),
                                                ID_INSTANCIA,
                                                "./files/erro/clientes.csv"));

                assertTrue(exception.getMessage().contains("CONCLUIDA"));

                var ordem = inOrder(repository);

                ordem.verify(repository).bloquearCarga(10L);
                ordem.verify(repository).buscarPorId(10L);

                verifyNoInteractions(processamentoArquivoRepository);
        }

        @Test
        void deveImpedirReinicioQuandoCargaNaoExiste() {

                doThrow(new IllegalArgumentException(
                                "Carga lógica não encontrada: 10"))
                                .when(repository)
                                .bloquearCarga(10L);

                var exception = assertThrows(
                                IllegalArgumentException.class,
                                () -> service.reservarTentativaReinicio(
                                                10L,
                                                42L,
                                                UUID.randomUUID(),
                                                ID_INSTANCIA,
                                                "./files/erro/clientes.csv"));

                assertEquals(
                                "Carga lógica não encontrada: 10",
                                exception.getMessage());

                verify(repository, never()).buscarPorId(anyLong());

                verifyNoInteractions(processamentoArquivoRepository);
        }

        @Test
        void deveImpedirReinicioQuandoProcessamentoPertenceAOutraCarga() {

                when(repository.buscarPorId(10L))
                                .thenReturn(Optional.of(
                                                carga(StatusCargaLogica.INCOMPLETA)));

                when(processamentoArquivoRepository.buscarIdCargaLogica(42L))
                                .thenReturn(20L);

                var exception = assertThrows(
                                IllegalArgumentException.class,
                                () -> service.reservarTentativaReinicio(
                                                10L,
                                                42L,
                                                UUID.randomUUID(),
                                                ID_INSTANCIA,
                                                "./files/erro/clientes.csv"));

                assertEquals(
                                "O processamento 42 não pertence à carga lógica 10",
                                exception.getMessage());

                verify(processamentoArquivoRepository, never())
                                .reservarTentativa(
                                                anyLong(),
                                                any(UUID.class),
                                                any(UUID.class),
                                                anyString());
        }

        @Test
        void deveRetornarFalseQuandoReservaDeReinicioForRecusada() {

                UUID idTentativa = UUID.randomUUID();
                String caminhoArquivo = "./files/erro/clientes.csv";

                when(repository.buscarPorId(10L))
                                .thenReturn(Optional.of(
                                                carga(StatusCargaLogica.INCOMPLETA)));

                when(processamentoArquivoRepository.buscarIdCargaLogica(42L))
                                .thenReturn(10L);

                when(processamentoArquivoRepository.reservarTentativa(
                                42L,
                                idTentativa,
                                ID_INSTANCIA,
                                caminhoArquivo))
                                .thenReturn(false);

                boolean resultado = service.reservarTentativaReinicio(
                                10L,
                                42L,
                                idTentativa,
                                ID_INSTANCIA,
                                caminhoArquivo);

                assertFalse(resultado);

                verify(processamentoArquivoRepository)
                                .reservarTentativa(
                                                42L,
                                                idTentativa,
                                                ID_INSTANCIA,
                                                caminhoArquivo);
        }

}
