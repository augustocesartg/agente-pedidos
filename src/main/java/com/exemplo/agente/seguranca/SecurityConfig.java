package com.exemplo.agente.seguranca;

import java.util.HashMap;
import java.util.Map;

import jakarta.servlet.DispatcherType;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    // Usuários de exemplo, em memória. Em produção viriam de um banco ou de um provedor de identidade.
    // Cada usuário corresponde a um cliente da loja.
    private record UsuarioDeExemplo(String senha, Long clienteId) {}

    private static final Map<String, UsuarioDeExemplo> USUARIOS = Map.of(
        "ana", new UsuarioDeExemplo("ana123", 42L),
        "bruno", new UsuarioDeExemplo("bruno123", 7L));

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
            .authorizeHttpRequests(auth -> auth
                // O streaming termina num despacho assíncrono e os erros num despacho de erro;
                // a requisição original já foi autenticada, então esses despachos são liberados
                .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                .requestMatchers("/actuator/health").permitAll()
                .anyRequest().authenticated())
            .httpBasic(Customizer.withDefaults())
            // API sem sessão nem formulário: cada requisição envia as credenciais
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(csrf -> csrf.disable())
            .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    UserDetailsService userDetailsService(PasswordEncoder encoder) {
        Map<String, String> senhasCodificadas = new HashMap<>();
        USUARIOS.forEach((usuario, dados) -> senhasCodificadas.put(usuario, encoder.encode(dados.senha())));

        // Um objeto novo a cada login: o Spring Security apaga a senha do usuário autenticado depois do login
        return usuario -> {
            UsuarioDeExemplo dados = USUARIOS.get(usuario);
            if (dados == null) {
                throw new UsernameNotFoundException(usuario);
            }
            return new UsuarioDaLoja(usuario, senhasCodificadas.get(usuario), dados.clienteId());
        };
    }
}
