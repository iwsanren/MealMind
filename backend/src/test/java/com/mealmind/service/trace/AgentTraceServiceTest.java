package com.mealmind.service.trace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mealmind.dto.trace.TraceLabelRequest;
import com.mealmind.entity.RequestTraceRow;
import com.mealmind.exception.MealException;
import com.mealmind.exception.NotFoundException;
import com.mealmind.mapper.AgentTraceMapper;
import com.mealmind.model.SlotBundle;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentTraceServiceTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 1, 1, 0, 0);
    private static final LocalDateTime END = LocalDateTime.of(2026, 1, 2, 0, 0);

    private final AgentTraceMapper mapper = mock(AgentTraceMapper.class);
    private final AgentTraceService service = new AgentTraceService(mapper, new ObjectMapper());

    // ---- time-range query ----

    @Test
    void anInvalidTimeRangeIsRejectedBeforeAnyQuery() {
        // start missing, end missing, start == end, start after end
        assertThatThrownBy(() -> service.findByTimeRange(1L, null, END, false, null))
                .isInstanceOf(MealException.class).hasMessageContaining("time range");
        assertThatThrownBy(() -> service.findByTimeRange(1L, START, null, false, null))
                .isInstanceOf(MealException.class);
        assertThatThrownBy(() -> service.findByTimeRange(1L, START, START, false, null))
                .isInstanceOf(MealException.class);
        assertThatThrownBy(() -> service.findByTimeRange(1L, END, START, false, null))
                .isInstanceOf(MealException.class);
        verifyNoInteractions(mapper);
    }

    @Test
    void onlyAnExplicitTrueMeansOnlyUnlabeledAndAMissingLimitUsesTheDefault() {
        service.findByTimeRange(1L, START, END, true, null);
        service.findByTimeRange(1L, START, END, null, null);
        service.findByTimeRange(1L, START, END, false, null);

        verify(mapper).findByTimeRange(1L, START, END, true, 200);
        // null and false both mean "labeled and unlabeled alike"
        verify(mapper, org.mockito.Mockito.times(2)).findByTimeRange(1L, START, END, false, 200);
    }

    @Test
    void aCallerSuppliedLimitIsClampedToTheAllowedRange() {
        service.findBySessionId(1L, "sess_a", 5000);
        service.findBySessionId(1L, "sess_a", 0);
        service.findBySessionId(1L, "sess_a", -3);
        service.findBySessionId(1L, "sess_a", 50);

        verify(mapper).findBySessionId(1L, "sess_a", 1000);
        verify(mapper, org.mockito.Mockito.times(2)).findBySessionId(1L, "sess_a", 1);
        verify(mapper).findBySessionId(1L, "sess_a", 50);
    }

    @Test
    void aTraceThatIsNotFoundOrNotOwnedIsAnErrorNotAnEmptyAnswer() {
        when(mapper.findByTraceId(1L, "trace_1")).thenReturn(null);

        assertThatThrownBy(() -> service.findByTraceId(1L, "trace_1"))
                .isInstanceOf(NotFoundException.class).hasMessageContaining("not found or not owned");
    }

    // ---- labeling ----

    @Test
    void aBlankTraceIdOrMissingLabelIsRejectedWithoutTouchingTheDatabase() {
        TraceLabelRequest label = new TraceLabelRequest("RECOMMEND", null, null, null);

        assertThatThrownBy(() -> service.updateLabel(1L, null, label))
                .isInstanceOf(MealException.class).hasMessageContaining("traceId");
        assertThatThrownBy(() -> service.updateLabel(1L, "  ", label))
                .isInstanceOf(MealException.class).hasMessageContaining("traceId");
        assertThatThrownBy(() -> service.updateLabel(1L, "trace_1", null))
                .isInstanceOf(MealException.class).hasMessageContaining("Label");
        verify(mapper, never()).updateLabel(any());
    }

    @Test
    void labelingATraceThatIsNotFoundOrNotOwnedFails() {
        when(mapper.updateLabel(any())).thenReturn(0);

        assertThatThrownBy(() -> service.updateLabel(1L, "trace_1",
                new TraceLabelRequest("RECOMMEND", null, null, null)))
                .isInstanceOf(MealException.class).hasMessageContaining("not found or not owned");
    }

    @Test
    void theLabelIsStoredForTheCallerWithTheExpectedSlotsAsJson() {
        when(mapper.updateLabel(any())).thenReturn(1);
        SlotBundle slots = new SlotBundle(List.of("Lunch"), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of());

        service.updateLabel(7L, "trace_1", new TraceLabelRequest("RECOMMEND", slots, "ASK", "checked by hand"));

        ArgumentCaptor<RequestTraceRow> row = ArgumentCaptor.forClass(RequestTraceRow.class);
        verify(mapper).updateLabel(row.capture());
        assertThat(row.getValue().getUserId()).isEqualTo(7L);
        assertThat(row.getValue().getLabeledBy()).isEqualTo(7L);
        assertThat(row.getValue().getTraceId()).isEqualTo("trace_1");
        assertThat(row.getValue().getExpectedIntent()).isEqualTo("RECOMMEND");
        assertThat(row.getValue().getExpectedClarifyAction()).isEqualTo("ASK");
        assertThat(row.getValue().getLabelNote()).isEqualTo("checked by hand");
        assertThat(row.getValue().getExpectedSlots()).contains("\"mealTime\":[\"Lunch\"]");
    }

    @Test
    void aLabelWithoutExpectedSlotsStoresNullNotTheWordNull() {
        when(mapper.updateLabel(any())).thenReturn(1);

        service.updateLabel(7L, "trace_1", new TraceLabelRequest("RECOMMEND", null, null, null));

        ArgumentCaptor<RequestTraceRow> row = ArgumentCaptor.forClass(RequestTraceRow.class);
        verify(mapper).updateLabel(row.capture());
        assertThat(row.getValue().getExpectedSlots()).isNull();
    }
}
