package Next7gen.nexgen.Services;


import Next7gen.nexgen.Models.Admin;
import Next7gen.nexgen.Repositories.AdminRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AdminService {

    @Autowired
    private AdminRepository adminRepository;

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public boolean authenticate(String username, String password) {
        Admin admin = adminRepository.findByUsername(username);
        if (admin == null) return false;
        return passwordEncoder.matches(password, admin.getPassword());
    }

    public void createAdmin(String username, String password, String role) {
        Admin admin = new Admin();
        admin.setUsername(username);
        admin.setPassword(passwordEncoder.encode(password));
        admin.setRole(role);
        adminRepository.save(admin);
    }
}
