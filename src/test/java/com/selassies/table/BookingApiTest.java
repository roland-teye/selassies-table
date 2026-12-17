package com.selassies.table;

import java.util.UUID;

import static org.hamcrest.Matchers.endsWith;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class BookingApiTest {

        private static final String URL = "/api/v2/reservations";
        private static final String KEY_HEADER = "Idempotency-Key";
        private static final String BODY = """
                        {"tableId":3,"date":"2030-12-24","time":"19:30","partySize":3,
                         "guestName":"Yaa Boateng","phone":"0209988776"}
                        """;

        @Autowired
        private MockMvc mockMvc;

        private ResultActions create(String key, String body) throws Exception {
                return mockMvc.perform(post(URL).header(KEY_HEADER, key)
                                .contentType(MediaType.APPLICATION_JSON).content(body));
        }

        private static String newKey() {
                return UUID.randomUUID().toString();
        }

        @Test
        void createsAReservation() throws Exception {
                create(newKey(), BODY)
                                .andExpect(status().isCreated())
                                .andExpect(header().string("Location", endsWith("/api/v2/reservations/3")))
                                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                                .andExpect(jsonPath("$.id").value(3))
                                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                                .andExpect(jsonPath("$.endsAt").exists());
        }

        @Test
        void replaysARetryWithoutCreatingADuplicate() throws Exception {
                String key = newKey();
                create(key, BODY).andExpect(status().isCreated());

                create(key, BODY)
                                .andExpect(status().isCreated())
                                .andExpect(header().string("Location", endsWith("/api/v2/reservations/3")))
                                .andExpect(header().string("Idempotent-Replayed", "true"))
                                .andExpect(jsonPath("$.id").value(3));

                mockMvc.perform(get("/api/reservations")).andExpect(jsonPath("$.length()").value(3));
        }

        @Test
        void getsAReservation() throws Exception {
                create(newKey(), BODY);
                mockMvc.perform(get(URL + "/3"))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.guestName").value("Yaa Boateng"));
        }

        @Test
        void refusesATakenSlotWithTheRequestedSlot() throws Exception {
                create(newKey(), BODY);
                create(newKey(), BODY)
                                .andExpect(status().isConflict())
                                .andExpect(jsonPath("$.details.tableId").value(3))
                                .andExpect(jsonPath("$.details.date").value("2030-12-24"))
                                .andExpect(jsonPath("$.details.time").value("19:30"))
                                .andExpect(jsonPath("$.details.partySize").value(3));
        }

        @Test
        void rejectsAReusedKeyWithADifferentBody() throws Exception {
                String key = newKey();
                create(key, BODY);
                create(key, BODY.replace("\"partySize\":3", "\"partySize\":2"))
                                .andExpect(status().isUnprocessableContent())
                                .andExpect(jsonPath("$.fields['Idempotency-Key']").exists());
        }

        @Test
        void rejectsAnUnknownTable() throws Exception {
                create(newKey(), BODY.replace("\"tableId\":3", "\"tableId\":99"))
                                .andExpect(status().isUnprocessableContent())
                                .andExpect(jsonPath("$.fields.tableId").exists());
        }

        @Test
        void rejectsAPartyTooLargeForTheTable() throws Exception {
                create(newKey(), BODY.replace("\"partySize\":3", "\"partySize\":6"))
                                .andExpect(status().isUnprocessableContent())
                                .andExpect(jsonPath("$.fields.partySize").exists());
        }

        @Test
        void rejectsADateInThePast() throws Exception {
                create(newKey(), BODY.replace("2030-12-24", "2020-01-01"))
                                .andExpect(status().isUnprocessableContent())
                                .andExpect(jsonPath("$.fields.date").exists());
        }

        @Test
        void rejectsATimeOutsideSeatingHours() throws Exception {
                create(newKey(), BODY.replace("19:30", "09:00"))
                                .andExpect(status().isUnprocessableContent())
                                .andExpect(jsonPath("$.fields.time").exists());
        }

        @Test
        void rejectsAMissingKey() throws Exception {
                mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(BODY))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.fields['Idempotency-Key']").value("header is required"));
        }

        @Test
        void rejectsAKeyThatIsNotAUuid() throws Exception {
                create("abc", BODY)
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.fields['Idempotency-Key']").value("must be a UUID"));
        }

        @Test
        void rejectsAnInvalidBodyWithFieldDetail() throws Exception {
                create(newKey(), "{\"tableId\":3,\"guestName\":\"\"}")
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.fields.date").exists())
                                .andExpect(jsonPath("$.fields.partySize").exists())
                                .andExpect(jsonPath("$.fields.guestName").exists());
        }

        @Test
        void rejectsMalformedJson() throws Exception {
                create(newKey(), "{not json")
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.message").exists());
        }

        @Test
        void returns404ForAnUnknownReservation() throws Exception {
                mockMvc.perform(get(URL + "/999")).andExpect(status().isNotFound());
                mockMvc.perform(post(URL + "/999/cancellation")).andExpect(status().isNotFound());
                mockMvc.perform(get(URL + "/999/history")).andExpect(status().isNotFound());
        }

        @Test
        void cancellingTwiceKeepsOneEventAndFreesTheSlot() throws Exception {
                create(newKey(), BODY);
                mockMvc.perform(post(URL + "/3/cancellation"))
                                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
                mockMvc.perform(post(URL + "/3/cancellation"))
                                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));

                mockMvc.perform(get(URL + "/3/history"))
                                .andExpect(jsonPath("$.length()").value(2))
                                .andExpect(jsonPath("$[0].type").value("CREATED"))
                                .andExpect(jsonPath("$[1].type").value("CANCELLED"));

                create(newKey(), BODY).andExpect(status().isCreated());
        }

        @Test
        void listsAllReservationsWithStatus() throws Exception {
                create(newKey(), BODY);
                mockMvc.perform(get(URL))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(3))
                                .andExpect(jsonPath("$[2].id").value(3))
                                .andExpect(jsonPath("$[2].status").value("CONFIRMED"))
                                .andExpect(jsonPath("$[2].endsAt").exists());
        }

        @Test
        void listsReservationsInTimeOrderNotCreationOrder() throws Exception {
                create(newKey(), BODY.replace("19:30", "21:00")); // id 3, later
                create(newKey(), BODY.replace("\"tableId\":3", "\"tableId\":2")); // id 4, earlier
                mockMvc.perform(get(URL).param("date", "2030-12-24"))
                                .andExpect(jsonPath("$.length()").value(2))
                                .andExpect(jsonPath("$[0].id").value(4))
                                .andExpect(jsonPath("$[1].id").value(3));
        }

        @Test
        void includesCancelledReservationsThatV1Hides() throws Exception {
                mockMvc.perform(delete("/api/reservations/1")).andExpect(status().isNoContent());

                mockMvc.perform(get("/api/reservations")).andExpect(jsonPath("$.length()").value(1));
                mockMvc.perform(get(URL))
                                .andExpect(jsonPath("$.length()").value(2))
                                .andExpect(jsonPath("$[?(@.id == 1)].status").value("CANCELLED"));
        }

        @Test
        void filtersByStatus() throws Exception {
                mockMvc.perform(delete("/api/reservations/1"));
                mockMvc.perform(get(URL).param("status", "CANCELLED"))
                                .andExpect(jsonPath("$.length()").value(1))
                                .andExpect(jsonPath("$[0].id").value(1));
        }

        @Test
        void returnsAnEmptyListForADateWithNoReservations() throws Exception {
                mockMvc.perform(get(URL).param("date", "2030-01-01"))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.length()").value(0));
        }

        @Test
        void rejectsAnUnknownStatus() throws Exception {
                mockMvc.perform(get(URL).param("status", "FOO"))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.fields.status").value("has the wrong format"));
        }

        @Test
        void v1DeleteIsASoftCancelVisibleInV2() throws Exception {
                mockMvc.perform(delete("/api/reservations/1")).andExpect(status().isNoContent());
                mockMvc.perform(get("/api/reservations/1")).andExpect(status().isNotFound());
                mockMvc.perform(delete("/api/reservations/1")).andExpect(status().isNotFound());

                mockMvc.perform(get(URL + "/1")).andExpect(jsonPath("$.status").value("CANCELLED"));
                mockMvc.perform(get(URL + "/1/history"))
                                .andExpect(jsonPath("$[0].type").value("CANCELLED"))
                                .andExpect(jsonPath("$[0].channel").value("API_V1"));
        }

        @Test
        void v1UpdateIsRecordedInHistory() throws Exception {
                mockMvc.perform(put("/api/reservations/2").contentType(MediaType.APPLICATION_JSON)
                                .content(BODY)).andExpect(status().isOk());

                mockMvc.perform(get(URL + "/2/history"))
                                .andExpect(jsonPath("$[0].type").value("UPDATED"))
                                .andExpect(jsonPath("$[0].channel").value("API_V1"));
        }

        @Test
        void v2ReservationsAppearInTheV1List() throws Exception {
                create(newKey(), BODY);
                mockMvc.perform(get("/api/reservations").param("date", "2030-12-24"))
                                .andExpect(jsonPath("$.length()").value(1));
        }
}