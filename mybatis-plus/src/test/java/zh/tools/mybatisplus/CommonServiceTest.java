package zh.tools.mybatisplus;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import zh.tools.common.map.FilterMap;
import zh.tools.common.paging.FilterRequest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CommonServiceTest {

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void convertsZeroBasedPagesAndPreservesSortAndBindings() {
        RecordMapper mapper = mock(RecordMapper.class);
        TestService service = new TestService(mapper);
        when(mapper.selectPage(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        FilterRequest request = new FilterRequest().setPage(1).setSize(5)
                .setOrders(Arrays.asList(
                        new FilterRequest.Order().setSortProperty("displayName")
                                .setDirection(FilterRequest.Direction.ASC),
                        new FilterRequest.Order().setSortProperty("id")
                                .setDirection(FilterRequest.Direction.DESC)))
                .put("displayName", "Alice");

        IPage<Record> result = service.filter(request);

        assertEquals(2, result.getCurrent());
        assertEquals(5, result.getSize());
        ArgumentCaptor<QueryWrapper<Record>> queryCaptor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).selectPage(same(result), queryCaptor.capture());
        QueryWrapper<Record> query = queryCaptor.getValue();
        assertEquals("(display_name = ?) ORDER BY display_name ASC,id DESC",
                query.getSqlSegment().replaceAll("#\\{[^}]+}", "?"));
        assertEquals(Collections.singletonList("Alice"),
                new ArrayList<>(query.getParamNameValuePairs().values()));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void defaultListQueryStillSortsByDescendingId() {
        RecordMapper mapper = mock(RecordMapper.class);
        TestService service = new TestService(mapper);
        when(mapper.selectList(any())).thenReturn(Collections.emptyList());

        assertTrue(service.filter(FilterMap.newFilterMap()).isEmpty());

        ArgumentCaptor<QueryWrapper<Record>> queryCaptor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).selectList(queryCaptor.capture());
        assertEquals(" ORDER BY id DESC", queryCaptor.getValue().getSqlSegment());
    }

    private interface RecordMapper extends BaseMapper<Record> {
    }

    private static class TestService extends CommonService<RecordMapper, Record, Long> {
        TestService(RecordMapper mapper) {
            this.baseMapper = mapper;
        }
    }

    private static class Record implements BaseEntity<Long> {
        private Long id;

        @Override
        public Long getId() {
            return id;
        }

        @Override
        public void setId(Long id) {
            this.id = id;
        }
    }
}
