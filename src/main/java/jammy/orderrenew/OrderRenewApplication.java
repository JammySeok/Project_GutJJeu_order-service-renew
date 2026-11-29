package jammy.orderrenew;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class OrderRenewApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderRenewApplication.class, args);
    }

}
