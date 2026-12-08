package internship_registration;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.TimeZone;

@SpringBootApplication
public class InternshipRegistrationApplication {

	public static void main(String[] args) {
		// All dates in this app are India time: batch registration windows, OTP expiry, letters, emails.
		// Without this, a server set to UTC would open and close registrations 5.5 hours late.
		TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"));
		SpringApplication.run(InternshipRegistrationApplication.class, args);
	}

}