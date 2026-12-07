package zh.tools.jpa;

import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import zh.tools.common.map.FilterMap;

import javax.persistence.Entity;
import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import javax.persistence.EnumType;
import javax.persistence.Enumerated;
import javax.persistence.Id;
import javax.persistence.ManyToOne;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class FilterQueryTest {

    private static EntityManagerFactory factory;
    private EntityManager entityManager;
    private BaseFilterService<Person, Long> service;

    @BeforeAll
    static void createDatabase() {
        factory = new Configuration()
                .addAnnotatedClass(Person.class)
                .addAnnotatedClass(Department.class)
                .setProperty("hibernate.connection.driver_class", "org.h2.Driver")
                .setProperty("hibernate.connection.url", "jdbc:h2:mem:filter_" + UUID.randomUUID())
                .setProperty("hibernate.dialect", "org.hibernate.dialect.H2Dialect")
                .setProperty("hibernate.hbm2ddl.auto", "create-drop")
                .setProperty("hibernate.show_sql", "false")
                .buildSessionFactory();
    }

    @AfterAll
    static void closeDatabase() {
        if (factory != null) {
            factory.close();
        }
    }

    @BeforeEach
    void populateDatabase() {
        entityManager = factory.createEntityManager();
        entityManager.getTransaction().begin();
        Department it = new Department(1L, "IT");
        Department hr = new Department(2L, "HR");
        entityManager.persist(it);
        entityManager.persist(hr);
        entityManager.persist(new Person(1L, "Alice", 18, Status.ACTIVE,
                LocalDate.of(2024, 1, 1), null, it));
        entityManager.persist(new Person(2L, "Bob", 25, Status.ACTIVE,
                LocalDate.of(2024, 2, 1), "B", it));
        entityManager.persist(new Person(3L, "Carol", 40, Status.DISABLED,
                LocalDate.of(2024, 3, 1), "C", hr));
        entityManager.persist(new Person(4L, "Dora", 30, Status.ACTIVE,
                LocalDate.of(2024, 4, 1), "D", hr));
        entityManager.flush();
        entityManager.clear();
        PersonRepository repository = new JpaRepositoryFactory(entityManager)
                .getRepository(PersonRepository.class);
        service = new BaseFilterService<Person, Long>() {
            @Override
            public BaseRepositorySupport<Person, Long> repository() {
                return repository;
            }
        };
    }

    @AfterEach
    void rollbackDatabase() {
        if (entityManager != null) {
            if (entityManager.getTransaction().isActive()) {
                entityManager.getTransaction().rollback();
            }
            entityManager.close();
        }
    }

    @Test
    void filtersScalarValuesThroughThePublicService() {
        assertEquals(Arrays.asList("Bob"), names(FilterMap.newFilterMap().set("age", 25)));
    }

    @Test
    void filtersNestedLogicalGroups() {
        FilterMap<String, Object> filter = FilterMap.newFilterMap().wrapList("$and", group -> {
            group.add(FilterMap.newFilterMap().set("status", "ACTIVE"));
            group.add(FilterMap.newFilterMap().wrapList("$or", alternatives -> {
                alternatives.add(FilterMap.newFilterMap().wrapper("age", value -> value.set("$lt", 20)));
                alternatives.add(FilterMap.newFilterMap().wrapper("age", value -> value.set("$ge", 30)));
            }));
        });
        assertEquals(Arrays.asList("Alice", "Dora"), names(filter));
    }

    @Test
    void filtersMapLogicalGroups() {
        assertEquals(Arrays.asList("Alice", "Carol"), names(FilterMap.newFilterMap()
                .wrapper("$or", group -> group.set("name", "Alice").set("age", 40))));
        assertEquals(Arrays.asList("Bob"), names(FilterMap.newFilterMap()
                .wrapper("$and", group -> group.set("status", "ACTIVE").set("age", 25))));
    }

    @Test
    void convertsEnumNamesInEqualityAndMembershipFilters() {
        assertEquals(Arrays.asList("Carol"), names(FilterMap.newFilterMap().set("status", "DISABLED")));
        assertEquals(Arrays.asList("Alice", "Bob", "Dora"), names(FilterMap.newFilterMap()
                .set("status", Arrays.asList("ACTIVE"))));
    }

    @Test
    void resolvesAssociationPropertyPathsAndNestedMaps() {
        assertEquals(Arrays.asList("Alice", "Bob"), names(FilterMap.newFilterMap()
                .set("department.name", "IT")));
        assertEquals(Arrays.asList("Carol", "Dora"), names(FilterMap.newFilterMap()
                .wrapper("department", value -> value.set("name", "HR"))));
    }

    @Test
    void convertsStringDatesForComparisonAndInclusiveRanges() {
        assertEquals(Arrays.asList("Carol", "Dora"), names(FilterMap.newFilterMap()
                .wrapper("birthDate", value -> value.set("$gt", "2024-02-01"))));
        assertEquals(Arrays.asList("Bob", "Carol"), names(FilterMap.newFilterMap()
                .wrapper("birthDate", value -> value.set("$between",
                        Arrays.asList("2024-02-01", "2024-03-01")))));
    }

    @Test
    void preservesStartsWithWildcardSemantics() {
        assertEquals(Arrays.asList("Alice"), names(FilterMap.newFilterMap().set("name", "Al%")));
    }

    @Test
    void distinguishesNullMarkersFromIgnoredNullAndBlankValues() {
        assertEquals(Arrays.asList("Alice"), names(FilterMap.newFilterMap().set("nickname", "$n")));
        assertEquals(Arrays.asList("Bob", "Carol", "Dora"), names(FilterMap.newFilterMap()
                .set("nickname", "$nn")));
        assertEquals(Arrays.asList("Alice", "Bob", "Carol", "Dora"), names(FilterMap.newFilterMap()
                .set("nickname", null).set("name", " ")));
    }

    @Test
    void comparesPropertiesWhenComparisonValueIsNotADate() {
        assertEquals(Arrays.asList("Alice", "Bob", "Carol", "Dora"), names(FilterMap.newFilterMap()
                .wrapper("age", value -> value.set("$gt", "id"))));
    }

    @Test
    void returnsZeroBasedPagesWithStableSortAndFilteredTotals() {
        Page<Person> page = service.filter(FilterMap.newFilterMap().set("status", "ACTIVE"),
                PageRequest.of(1, 2, Sort.by("id")));
        assertEquals(Arrays.asList("Dora"), page.getContent().stream()
                .map(person -> person.name).collect(Collectors.toList()));
        assertEquals(3, page.getTotalElements());
        assertEquals(2, page.getTotalPages());
        assertEquals(1, page.getNumber());
    }

    @Test
    void convertsFilterRequestPaginationAndSort() {
        JpaFilterRequest request = new JpaFilterRequest();
        request.setPage(1);
        request.setSize(2);
        request.put("status", "ACTIVE");
        Page<Person> page = service.filter(request);
        assertEquals(Arrays.asList("Alice"), page.getContent().stream()
                .map(person -> person.name).collect(Collectors.toList()));
        assertEquals(3, page.getTotalElements());
    }

    private List<String> names(FilterMap<String, Object> filter) {
        return service.filter(filter, Sort.by("id")).stream()
                .map(person -> person.name)
                .collect(Collectors.toList());
    }

    interface PersonRepository extends BaseRepositorySupport<Person, Long> {
    }

    enum Status {
        ACTIVE, DISABLED
    }

    @Entity(name = "FilterPerson")
    public static class Person {
        @Id
        Long id;
        String name;
        Integer age;
        @Enumerated(EnumType.STRING)
        Status status;
        LocalDate birthDate;
        String nickname;
        @ManyToOne
        Department department;

        protected Person() {
        }

        Person(Long id, String name, Integer age, Status status, LocalDate birthDate,
               String nickname, Department department) {
            this.id = id;
            this.name = name;
            this.age = age;
            this.status = status;
            this.birthDate = birthDate;
            this.nickname = nickname;
            this.department = department;
        }
    }

    @Entity(name = "FilterDepartment")
    public static class Department {
        @Id
        Long id;
        String name;

        protected Department() {
        }

        Department(Long id, String name) {
            this.id = id;
            this.name = name;
        }
    }
}
