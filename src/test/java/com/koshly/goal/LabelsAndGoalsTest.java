package com.koshly.goal;

import static com.koshly.testsupport.TestUsers.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import com.koshly.testsupport.KoshlyTest;

/** Labels, the tracking switches and savings goals (switches off here: no plan needed). */
@KoshlyTest
@Transactional
class LabelsAndGoalsTest {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private ResultActions postJson(RequestPostProcessor who, String url, String body) throws Exception {
        return mvc.perform(post(url).with(who).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private String savings(RequestPostProcessor who, String name, String balance, String labelId, boolean track)
            throws Exception {
        return id(postJson(who, "/api/accounts", """
                {"type":"depository","subtype":"savings","name":"%s","institution":"Bank","last4":"1111",
                 "balance":%s,"labelId":%s,"trackExpenses":true,"trackSavings":%s}
                """.formatted(name, balance, labelId == null ? "null" : "\"" + labelId + "\"", track))
                .andExpect(status().isCreated()));
    }

    @Test
    void labelsGroupAccounts() throws Exception {
        String kids = id(postJson(user("alice"), "/api/labels", "{\"name\":\"Kids\",\"color\":\"#0F766E\"}")
                .andExpect(status().isCreated()));
        // Same name twice (any capitals) is refused.
        postJson(user("alice"), "/api/labels", "{\"name\":\"kids\",\"color\":\"#0F766E\"}")
                .andExpect(status().isConflict());

        String account = savings(user("alice"), "College fund", "1500", kids, true);
        mvc.perform(get("/api/accounts/" + account).with(user("alice")))
                .andExpect(jsonPath("$.labelId").value(kids))
                .andExpect(jsonPath("$.trackSavings").value(true));

        // Someone else's label can't be used.
        postJson(user("mallory"), "/api/accounts", """
                {"type":"depository","subtype":"savings","name":"X","institution":"Bank","last4":"2222",
                 "balance":1,"labelId":"%s","trackExpenses":true,"trackSavings":true}
                """.formatted(kids)).andExpect(status().isBadRequest());

        // Deleting the label moves its account to the label chosen.
        String family = id(postJson(user("alice"), "/api/labels", "{\"name\":\"Family\",\"color\":\"#2563EB\"}")
                .andExpect(status().isCreated()));
        mvc.perform(delete("/api/labels/" + kids).param("moveTo", family).with(user("alice")))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/accounts/" + account).with(user("alice")))
                .andExpect(jsonPath("$.labelId").value(family));

        // The last label can't be deleted: every item needs one.
        mvc.perform(delete("/api/labels/" + family).with(user("alice"))).andExpect(status().isConflict());
    }

    @Test
    void anItemWithoutAChosenLabelGetsMe() throws Exception {
        String account = savings(user("frank"), "Checking", "100", null, true);
        String labels = mvc.perform(get("/api/labels").with(user("frank")))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Me"))
                .andReturn().getResponse().getContentAsString();
        String me = JsonPath.read(labels, "$[0].id");
        mvc.perform(get("/api/accounts/" + account).with(user("frank")))
                .andExpect(jsonPath("$.labelId").value(me));
        // An edit that sends no label keeps the one it has.
        mvc.perform(put("/api/accounts/" + account).with(user("frank")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"depository","subtype":"savings","name":"Checking","institution":"Bank",
                                 "last4":"1111","balance":200}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.labelId").value(me));
    }

    @Test
    void aGoalAddsUpItsAccountsThatCountTowardSavings() throws Exception {
        String a = savings(user("bob"), "Emergency", "3000", null, true);
        String b = savings(user("bob"), "Vacation pot", "500", null, false); // still counts toward the goal
        String goal = id(postJson(user("bob"), "/api/savings-goals", """
                {"name":"Emergency fund","targetAmount":10000,"targetDate":"2099-12-01","accountIds":["%s","%s"]}
                """.formatted(a, b)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.saved").value(3500))
                .andExpect(jsonPath("$.remaining").value(6500))
                .andExpect(jsonPath("$.progress").value(0.35))
                .andExpect(jsonPath("$.currency").value("USD")));

        mvc.perform(put("/api/savings-goals/" + goal).with(user("bob")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Emergency fund\",\"targetAmount\":3000,\"accountIds\":[\"" + a + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.progress").value(1.0))
                .andExpect(jsonPath("$.monthlyNeeded").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(get("/api/savings-goals").with(user("bob"))).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void includeInTotalsOnlyChangesTheNetBalance() throws Exception {
        savings(user("erin"), "Mine", "3000", null, true);
        String kids = savings(user("erin"), "Kids", "500", null, false); // switched off
        postJson(user("erin"), "/api/accounts", """
                {"type":"credit","subtype":"credit_card","name":"Kid's card","institution":"Bank","last4":"3333","balance":200,
                 "creditCard":{"creditLimit":1000,"statementBalance":200,"minimumDue":25,"dueDay":15,"apr":20,"color":"#1E3A8A"},
                 "trackExpenses":false,"trackSavings":false}
                """).andExpect(status().isCreated());
        // Section totals count everything; the net balance leaves out what's switched off.
        mvc.perform(get("/api/dashboard").with(user("erin")))
                .andExpect(jsonPath("$.cash").value(3500))
                .andExpect(jsonPath("$.cardDebt").value(200))
                .andExpect(jsonPath("$.totalLimit").value(1000))
                .andExpect(jsonPath("$.netBalance").value(3000));

        // Switching it back on puts it back in the net balance.
        mvc.perform(put("/api/accounts/" + kids).with(user("erin")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"depository","subtype":"savings","name":"Kids","institution":"Bank",
                                 "last4":"1111","balance":500,"trackExpenses":true,"trackSavings":true}
                                """))
                .andExpect(status().isOk());
        mvc.perform(get("/api/dashboard").with(user("erin"))).andExpect(jsonPath("$.netBalance").value(3500));
    }

    @Test
    void aGoalUsesOnlyYourOwnBankAccounts() throws Exception {
        String theirs = savings(user("carol"), "Carol's", "100", null, true);
        postJson(user("dave"), "/api/savings-goals",
                "{\"name\":\"Mine\",\"targetAmount\":100,\"accountIds\":[\"" + theirs + "\"]}")
                .andExpect(status().isBadRequest());
    }
}
