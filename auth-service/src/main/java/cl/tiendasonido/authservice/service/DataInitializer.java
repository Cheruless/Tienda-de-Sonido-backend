package cl.tiendasonido.authservice.service;

import cl.tiendasonido.authservice.entity.Rol;
import cl.tiendasonido.authservice.entity.Usuario;
import cl.tiendasonido.authservice.repository.RolRepository;
import cl.tiendasonido.authservice.repository.UsuarioRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
public class DataInitializer implements CommandLineRunner {

    private final RolRepository rolRepository;
    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;
    private final Environment env;

    public DataInitializer(RolRepository rolRepository,
                           UsuarioRepository usuarioRepository,
                           PasswordEncoder passwordEncoder,
                           Environment env) {
        this.rolRepository = rolRepository;
        this.usuarioRepository = usuarioRepository;
        this.passwordEncoder = passwordEncoder;
        this.env = env;
    }

    @Override
    public void run(String... args) {
        Rol admin = rolRepository.findByNombre("ADMIN")
                .orElseGet(() -> rolRepository.save(new Rol("ADMIN")));
        Rol cliente = rolRepository.findByNombre("CLIENTE")
                .orElseGet(() -> rolRepository.save(new Rol("CLIENTE")));

        // Seed solo-desarrollo: las contraseñas vienen de variables de entorno (ver .env.example)
        String passAdmin = env.getProperty("SEED_ADMIN_PASSWORD", "changeme-admin");
        String passDemo = env.getProperty("SEED_DEMO_PASSWORD", "changeme-demo");
        crearSiNoExiste("Administrador", "admin@sonidovivo.cl", passAdmin, admin);
        crearSiNoExiste("Usuario Demo", "demo@sonidovivo.cl", passDemo, cliente);
    }

    private void crearSiNoExiste(String nombre, String email, String rawPassword, Rol rol) {
        if (usuarioRepository.existsByEmail(email)) return;
        Usuario u = new Usuario();
        u.setNombre(nombre);
        u.setEmail(email);
        u.setPassword(passwordEncoder.encode(rawPassword));
        u.setRoles(Set.of(rol));
        usuarioRepository.save(u);
    }
}