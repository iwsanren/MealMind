package com.mealmind.controller;

import com.mealmind.dto.meal.MealRequest;
import com.mealmind.dto.meal.MealResponse;
import com.mealmind.security.CurrentUserId;
import com.mealmind.service.meal.MealService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/meals")
public class MealController {

    private final MealService mealService;

    public MealController(MealService mealService) {
        this.mealService = mealService;
    }

    // The user always comes from the verified token (@CurrentUserId), never from a header, the path or the body.
    @GetMapping("/personal")
    public List<MealResponse> findPersonal(
            @CurrentUserId Long userId) {
        return mealService.findPersonalMeals(userId).stream().map(MealResponse::from).toList();
    }

    @PostMapping("/personal")
    public MealResponse createPersonal(
            @CurrentUserId Long userId,
            @RequestBody MealRequest request) {
        return MealResponse.from(mealService.createPersonalMeal(userId, request));
    }

    // Public library is shared and read-only here; no login needed.
    @GetMapping("/public")
    public List<MealResponse> findPublic() {
        return mealService.findPublicMeals().stream()
                .map(MealResponse::from)
                .toList();
    }

    // Update an existing personal meal; body carries the full new state.
    @PutMapping("/personal/{mealId}")
    public MealResponse updatePersonal(
            @CurrentUserId Long userId,
            @PathVariable Long mealId,
            @RequestBody MealRequest request) {
        return MealResponse.from(mealService.updatePersonalMeal(userId, mealId, request));
    }

    // Delete a personal meal. Service raises NotFoundException (-> 404) when 0 rows match,
    // i.e. the id does not exist or is not owned by this user.
    @DeleteMapping("/personal/{mealId}")
    public void deletePersonal(
            @CurrentUserId Long userId,
            @PathVariable Long mealId) {
        mealService.deletePersonalMeal(userId, mealId);
    }
}
