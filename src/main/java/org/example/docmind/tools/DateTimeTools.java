package org.example.docmind.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/** The model does not know today's date. This tool tells it. */
@Component
public class DateTimeTools {

    @Tool(description = "Get the current date, time and time zone of the user. Use it for any question about today, now, or relative dates.")
    public String now() {
        return ZonedDateTime.now().format(DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd HH:mm z"));
    }
}
