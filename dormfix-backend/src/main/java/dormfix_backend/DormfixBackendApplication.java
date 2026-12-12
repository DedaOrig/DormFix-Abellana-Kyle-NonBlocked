package dormfix_backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication
@EnableAsync
public class DormfixBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(DormfixBackendApplication.class, args);
	}

}
