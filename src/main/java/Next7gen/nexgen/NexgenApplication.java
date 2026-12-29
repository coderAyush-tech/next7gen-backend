package Next7gen.nexgen;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@org.springframework.scheduling.annotation.EnableAsync
@SpringBootApplication  // Remove the exclude
public class NexgenApplication {
	public static void main(String[] args) {
		SpringApplication.run(NexgenApplication.class, args);
		System.out.println("🚀 Next7Gen Backend Started on port 8080");
		System.out.println("📡 API Base: http://localhost:8080/api");
	}
}