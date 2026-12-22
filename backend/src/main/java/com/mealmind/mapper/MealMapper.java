package com.mealmind.mapper;

import com.mealmind.entity.MealItemRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface MealMapper {

    int insert(MealItemRow row);                                           // useGeneratedKeys -> row.id

    int updatePersonal(MealItemRow row);                                   // returns affected rows

    int deletePersonal(@Param("id") Long id, @Param("userId") Long userId);

    MealItemRow findPersonalById(@Param("id") Long id, @Param("userId") Long userId);

    List<MealItemRow> findPersonalMeals(@Param("userId") Long userId);

    List<MealItemRow> findPublicMeals();

    /** Public meals plus this user's own personal meals; ids that match neither are simply absent. */
    List<MealItemRow> findAccessibleByIds(@Param("ids") List<Long> ids, @Param("userId") Long userId);

    /** When a meal of this library was last added or changed; null for an empty library. A delete leaves no mark. */
    LocalDateTime findLastChange(@Param("personal") boolean personal, @Param("userId") Long userId);

    int countPersonalMeals(@Param("userId") Long userId);                  // wired now, used by Orchestrator later


    /** Whole amounts above maxPrice that make at least one more fitting meal affordable, lowest first. */
    List<BigDecimal> findHigherBudgets(
            @Param("personal") boolean personal,
            @Param("userId") Long userId,
            @Param("mealTimeJson") String mealTimeJson,
            @Param("excludeAllergensJson") String excludeAllergensJson,
            @Param("excludeIds") List<Long> excludeIds,
            @Param("maxPrice") BigDecimal maxPrice,
            @Param("ceiling") BigDecimal ceiling,
            @Param("limit") int limit
    );

    // over meal_item returning up to N candidate rows for the ranking layer.
    List<MealItemRow> search(
            @Param("personal") boolean personal,          // true = PERSONAL library, false = PUBLIC
            @Param("userId") Long userId,                  // only used when personal = true
            @Param("mealTimeJson") String mealTimeJson,
            @Param("moodJson") String moodJson,
            @Param("sceneJson") String sceneJson,
            @Param("healthGoalJson") String healthGoalJson,
            @Param("cuisineJson") String cuisineJson,
            @Param("tasteJson") String tasteJson,
            @Param("convenienceJson") String convenienceJson,
            @Param("maxPrice") BigDecimal maxPrice,              // null = no budget cap
            @Param("excludeAllergensJson") String excludeAllergensJson, // "[]" = no allergen filter
            @Param("limit") int limit
    );
}