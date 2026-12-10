package dev.recipelite;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class RecipeApplication {
    public static void main(String[] args) {
        if (args.length > 0) {
            System.exit(RecipeAdmin.run(args));
        }
        SpringApplication.run(RecipeApplication.class);
    }
}
