package br.com.jards.filepulse.batch.service;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import br.com.jards.filepulse.batch.enums.EstadoAutorizacaoInstancia;
import br.com.jards.filepulse.batch.repository.InstanciaFilePulseRepository;
import jakarta.annotation.PreDestroy;
import lombok.extern.log4j.Log4j2;

@Service
@Log4j2
public class MonitoramentoInstanciaService {

    private final IdentidadeInstanciaService identidadeInstanciaService;
    private final InstanciaFilePulseRepository instanciaRepository;

    private final AtomicReference<EstadoAutorizacaoInstancia> estadoAutorizacao = new AtomicReference<>(
            EstadoAutorizacaoInstancia.NAO_REGISTRADA);

    private volatile boolean registrada = false;
    private volatile boolean encerrando = false;

    public MonitoramentoInstanciaService(
            IdentidadeInstanciaService identidadeInstanciaService,
            InstanciaFilePulseRepository instanciaRepository) {

        this.identidadeInstanciaService = identidadeInstanciaService;
        this.instanciaRepository = instanciaRepository;
    }

    @EventListener(ApplicationReadyEvent.class)
    public synchronized void iniciarMonitoramento() {

        if (registrada || encerrando) {
            return;
        }

        UUID idInstancia = identidadeInstanciaService.obterIdInstancia();

        instanciaRepository.registrarInstancia(idInstancia);

        registrada = true;

        estadoAutorizacao.set(
                EstadoAutorizacaoInstancia.AUTORIZADA);

        log.info("Instância FilePulse registrada: {}", idInstancia);
    }

    @Scheduled(fixedDelay = 10000)
    public synchronized void atualizarHeartbeat() {

        if (!registrada || encerrando || !instanciaAutorizada()) {
            return;
        }

        UUID idInstancia = identidadeInstanciaService.obterIdInstancia();

        try {

            boolean atualizado = instanciaRepository.atualizarHeartbeat(idInstancia);

            if (!atualizado) {

                estadoAutorizacao.set(
                        EstadoAutorizacaoInstancia.AUTORIZACAO_PERDIDA);

                log.error(
                        "Autorização da instância perdida. Instância: {}",
                        idInstancia);
            }

        } catch (RuntimeException e) {

            estadoAutorizacao.set(
                    EstadoAutorizacaoInstancia.AUTORIZACAO_PERDIDA);

            log.error(
                    "Falha ao atualizar heartbeat da instância {}",
                    idInstancia, e);
        }
    }

    @EventListener(ContextClosedEvent.class)
    public void iniciarEncerramento() {

        encerrando = true;

        estadoAutorizacao.set(
                EstadoAutorizacaoInstancia.AUTORIZACAO_PERDIDA);
    }

    @PreDestroy
    public synchronized void encerrarMonitoramento() {

        iniciarEncerramento();

        if (!registrada) {
            return;
        }

        registrada = false;

        UUID idInstancia = identidadeInstanciaService.obterIdInstancia();

        try {

            boolean encerrada = instanciaRepository.registrarEncerramento(idInstancia);

            if (encerrada) {

                log.info(
                        "Encerramento da instância registrado: {}",
                        idInstancia);

            } else {

                log.warn(
                        "Encerramento da instância não registrado: {}",
                        idInstancia);
            }

        } catch (RuntimeException e) {

            log.error(
                    "Não foi possível registrar o encerramento da instância {}",
                    idInstancia, e);
        }
    }

    public boolean instanciaAutorizada() {

        return !encerrando
                && estadoAutorizacao.get() == EstadoAutorizacaoInstancia.AUTORIZADA;
    }
}