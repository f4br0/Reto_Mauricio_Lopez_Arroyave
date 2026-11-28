package com.altavista.transferencias.infrastructure.config;

import com.altavista.transferencias.application.port.in.ConsultarExtractoUseCase;
import com.altavista.transferencias.application.port.in.ConsultarTransferenciaUseCase;
import com.altavista.transferencias.application.port.in.TransferirUseCase;
import com.altavista.transferencias.application.port.out.CifradorDocumentos;
import com.altavista.transferencias.application.port.out.CuentaRepositorio;
import com.altavista.transferencias.application.port.out.EjecutorTransaccional;
import com.altavista.transferencias.application.port.out.MovimientoRepositorio;
import com.altavista.transferencias.application.port.out.OrdenRipiRepositorio;
import com.altavista.transferencias.application.port.out.TransferenciaRepositorio;
import com.altavista.transferencias.application.service.ConsultaTransferenciaService;
import com.altavista.transferencias.application.service.ExtractoService;
import com.altavista.transferencias.application.service.TransferenciaService;
import com.altavista.transferencias.infrastructure.adapter.out.crypto.CifradorAesGcm;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Ensambla la capa de aplicación (sin anotaciones de Spring) con sus adaptadores. */
@Configuration
class ApplicationConfig {

    @Bean
    Clock reloj() {
        return Clock.systemUTC();
    }

    @Bean
    CifradorDocumentos cifradorDocumentos(@Value("${app.crypto.key}") String clave) {
        return new CifradorAesGcm(clave);
    }

    @Bean
    TransferirUseCase transferirUseCase(CuentaRepositorio cuentas, MovimientoRepositorio movimientos,
                                        TransferenciaRepositorio transferencias, OrdenRipiRepositorio ordenes,
                                        CifradorDocumentos cifrador, EjecutorTransaccional transaccion, Clock reloj) {
        return new TransferenciaService(cuentas, movimientos, transferencias, ordenes, cifrador, transaccion, reloj);
    }

    @Bean
    ConsultarTransferenciaUseCase consultarTransferenciaUseCase(TransferenciaRepositorio transferencias) {
        return new ConsultaTransferenciaService(transferencias);
    }

    @Bean
    ConsultarExtractoUseCase consultarExtractoUseCase(CuentaRepositorio cuentas, MovimientoRepositorio movimientos,
                                                      @Value("${app.extracto.limite-maximo}") int limiteMaximo,
                                                      @Value("${app.extracto.dias-maximos}") int diasMaximos) {
        return new ExtractoService(cuentas, movimientos, limiteMaximo, diasMaximos);
    }
}
