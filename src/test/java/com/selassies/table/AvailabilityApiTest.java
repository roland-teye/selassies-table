package com.selassies.table;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class AvailabilityApiTest {

    private static final String URL = "/api/v2/availability";

    @Autowired
    private MockMvc mockMvc;

    private ResultActions search(String date, String time, String partySize) throws Exception {
        return mockMvc.perform(get(URL).param("date", date).param("time", time).param("partySize", partySize));
    }

    private void book(long tableId, String time) throws Exception {
        mockMvc.perform(post("/api/v2/reservations")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"tableId":%d,"date":"2030-12-24","time":"%s","partySize":3,
                                 "guestName":"Yaa Boateng","phone":"0209988776"}""".formatted(tableId, time)))
                .andExpect(status().isCreated());
    }

    @Test
    void listsTablesThatFitSmallestFirst() throws Exception {
        search("2030-12-24", "19:30", "3")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].tableId").value(2))
                .andExpect(jsonPath("$[1].tableId").value(3))
                .andExpect(jsonPath("$[2].tableId").value(4))
                .andExpect(jsonPath("$[0].seatingEndsAt").exists());
    }

    @Test
    void leavesOutATableWithAnOverlappingBooking() throws Exception {
        book(3, "19:30");
        search("2030-12-24", "20:00", "3")
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.tableId == 3)]").isEmpty());
    }

    @Test
    void listsATableAgainOnceItsBookingIsCancelled() throws Exception {
        book(3, "19:30");
        mockMvc.perform(post("/api/v2/reservations/3/cancellation")).andExpect(status().isOk());
        search("2030-12-24", "19:30", "3").andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void everyListedTableCanActuallyBeBooked() throws Exception {
        search("2030-12-24", "19:30", "3").andExpect(jsonPath("$.length()").value(3));
        book(2, "19:30");
        book(3, "19:30");
        book(4, "19:30");
        search("2030-12-24", "19:30", "3").andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void returnsAnEmptyListWhenNoTableIsBigEnough() throws Exception {
        search("2030-12-24", "19:30", "7")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void rejectsAMissingParameter() throws Exception {
        mockMvc.perform(get(URL).param("date", "2030-12-24").param("partySize", "3"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.time").exists());
    }

    @Test
    void rejectsAWronglyFormattedDateWithoutLeakingDetails() throws Exception {
        search("tomorrow", "19:30", "3")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.date").value("has the wrong format"));
    }

    @Test
    void appliesTheSameSeatingHoursAsBooking() throws Exception {
        search("2030-12-24", "09:00", "3")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.fields.time").exists());
    }
}