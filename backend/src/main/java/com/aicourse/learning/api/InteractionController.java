package com.aicourse.learning.api;

import com.aicourse.identity.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.validation.Valid;

import com.aicourse.shared.web.ApiResponse;
import com.aicourse.learning.model.ClassroomActivityVOs;
import com.aicourse.learning.model.ClassroomQuizVOs;
import com.aicourse.learning.model.InteractionVOs;
import com.aicourse.learning.api.dto.ClassroomQuizCreateDTO;
import com.aicourse.learning.api.dto.ClassroomQuizSubmitDTO;
import com.aicourse.learning.api.dto.RushCreateDTO;
import com.aicourse.learning.api.dto.SignInSubmitDTO;
import com.aicourse.learning.model.SignIn;
import com.aicourse.learning.model.SignInRecord;
import com.aicourse.learning.model.Vote;
import com.aicourse.learning.model.VoteRecord;
import com.aicourse.learning.domain.ClassroomActivityService;
import com.aicourse.learning.domain.ClassroomQuizService;
import com.aicourse.learning.domain.SignInService;
import com.aicourse.learning.domain.VoteService;
import com.aicourse.learning.model.VoteResultVO;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import com.aicourse.learning.api.dto.SignInSaveDTO;
import com.aicourse.learning.api.dto.VoteCastDTO;
import com.aicourse.learning.api.dto.VoteSaveDTO;

/**
 * 课堂互动接口（签到 / 投票）
 * 基础路径：/api/interaction
 */
@RestController
@RequestMapping("/interaction")
@Tag(name = "课堂互动")
public class InteractionController {

    private static final Logger log = LoggerFactory.getLogger(InteractionController.class);

    private final SignInService signInService;
    private final VoteService voteService;
    private final ClassroomActivityService classroomActivityService;
    private final ClassroomQuizService classroomQuizService;

    public InteractionController(SignInService signInService, VoteService voteService,
                                 ClassroomActivityService classroomActivityService,
                                 ClassroomQuizService classroomQuizService) {
        this.signInService = signInService;
        this.voteService = voteService;
        this.classroomActivityService = classroomActivityService;
        this.classroomQuizService = classroomQuizService;
    }

    // ===================== 签到（教师 / 管理员） =====================

    /** 教师/管理员创建一条新的签到活动 */
    @PostMapping("/sign-in")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<InteractionVOs.SignInVO> createSignIn(@Valid @RequestBody SignInSaveDTO dto, Authentication auth) {
        SignIn signIn = dto.toEntity();
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success("发起签到成功", InteractionVOs.SignInVO.from(signInService.createSignIn(signIn, userId, auth)));
    }

    /** 发布签到活动，开始接受学生签到 */
    @PostMapping("/sign-in/{id}/publish")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<InteractionVOs.SignInVO> publishSignIn(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success("已开始签到", InteractionVOs.SignInVO.from(signInService.publish(id, userId, auth)));
    }

    /** 结束签到活动 */
    @PostMapping("/sign-in/{id}/close")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<InteractionVOs.SignInVO> closeSignIn(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success("已结束签到", InteractionVOs.SignInVO.from(signInService.close(id, userId, auth)));
    }

    /** 列出某课程下的全部签到活动 */
    @GetMapping("/sign-in/course/{courseId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<InteractionVOs.SignInVO>> listSignIns(@PathVariable Long courseId, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        List<InteractionVOs.SignInVO> rows = InteractionVOs.SignInVO.from(
                signInService.listByCourse(courseId, userId, auth));
        long total = signInService.countEnrolled(courseId);
        java.util.Map<Long, Long> counts = signInService.countSignedByCourse(courseId);
        java.util.Map<Long, Long> signedByCourse = counts == null ? java.util.Map.of() : counts;
        rows.forEach(row -> {
            row.setSignedCount(signedByCourse.getOrDefault(row.getId(), 0L));
            row.setTotalCount(total);
        });
        return ApiResponse.success(rows);
    }

    /** 查询某次签到的全部签到记录 */
    @GetMapping("/sign-in/{id}/records")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<InteractionVOs.SignInRecordVO>> listSignInRecords(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(InteractionVOs.SignInRecordVO.from(signInService.listRecords(id, userId, auth)));
    }

    /** 教师手动补签/标记某学生的签到状态 */
    @PostMapping("/sign-in/{id}/manual")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<InteractionVOs.SignInRecordVO> manualMark(@PathVariable Long id,
                                               @Valid @RequestBody Map<String, String> body,
                                               Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        Long studentId = Long.valueOf(body.get("studentId"));
        String status = body.get("status");
        return ApiResponse.success("标记成功", InteractionVOs.SignInRecordVO.from(signInService.manualMark(id, studentId, status, userId, auth)));
    }

    // ===================== 签到（学生） =====================

    /** 学生查看本课程全部签到活动及本人签到状态 */
    @GetMapping("/sign-in/course/{courseId}/student")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<List<InteractionVOs.StudentSignInVO>> listStudentSignIns(@PathVariable Long courseId,
                                                                               Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(signInService.listStudentByCourse(courseId, userId));
    }

    /** 学生查看签到详情；服务层校验必须已选该课程。 */
    @GetMapping("/sign-in/{id}/detail")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<InteractionVOs.StudentSignInVO> studentSignInDetail(@PathVariable Long id,
                                                                          Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(InteractionVOs.StudentSignInVO.from(
                signInService.getStudentDetail(id, userId), signInService.myRecord(id, userId)));
    }

    /** 学生提交签到，记录 IP 与 UA 用于防代签 */
    @PostMapping("/sign-in/{id}/sign")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<InteractionVOs.SignInRecordVO> sign(@PathVariable Long id,
                                       @Valid @RequestBody SignInSubmitDTO dto,
                                       Authentication auth,
                                       HttpServletRequest request) {
        // 入参收 DTO：studentId/status/signTime/IP/UA 一律由服务端写入，防止替他人补签
        SignInRecord record = dto.toEntity();
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success("签到成功",
                InteractionVOs.SignInRecordVO.from(signInService.sign(id, record, userId, request.getRemoteAddr(), request.getHeader("User-Agent"))));
    }

    /** 查询当前学生在某次签到中的记录 */
    @GetMapping("/sign-in/{id}/my")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<InteractionVOs.SignInRecordVO> mySignIn(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(InteractionVOs.SignInRecordVO.from(signInService.myRecord(id, userId)));
    }

    // ===================== 投票（教师 / 管理员） =====================

    /** 教师/管理员创建一条新的投票活动 */
    @PostMapping("/vote")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<InteractionVOs.VoteVO> createVote(@Valid @RequestBody VoteSaveDTO dto, Authentication auth) {
        Vote vote = dto.toEntity();
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success("发起投票成功", InteractionVOs.VoteVO.from(voteService.createVote(vote, userId, auth)));
    }

    /** 发布投票活动，开始接受学生投票 */
    @PostMapping("/vote/{id}/publish")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<InteractionVOs.VoteVO> publishVote(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success("投票已发布", InteractionVOs.VoteVO.from(voteService.publish(id, userId, auth)));
    }

    /** 结束投票活动 */
    @PostMapping("/vote/{id}/close")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<InteractionVOs.VoteVO> closeVote(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success("已结束投票", InteractionVOs.VoteVO.from(voteService.close(id, userId, auth)));
    }

    /** 列出某课程下的全部投票活动 */
    @GetMapping("/vote/course/{courseId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<InteractionVOs.VoteVO>> listVotes(@PathVariable Long courseId, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(InteractionVOs.VoteVO.from(voteService.listByCourse(courseId, userId, auth)));
    }

    /** 学生查看本课程全部投票活动及本人选择 */
    @GetMapping("/vote/course/{courseId}/student")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<List<InteractionVOs.StudentVoteVO>> listStudentVotes(@PathVariable Long courseId,
                                                                           Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(voteService.listStudentByCourse(courseId, userId));
    }

    // ===================== 投票（公开查询 / 学生） =====================

    /** 公开查询某个投票活动的详情 */
    @GetMapping("/vote/{id}")
    public ApiResponse<InteractionVOs.VoteVO> getVote(@PathVariable Long id) {
        return ApiResponse.success(InteractionVOs.VoteVO.from(voteService.getDetail(id)));
    }

    /** 学生提交投票，记录 IP 与 UA 用于防代投 */
    @PostMapping("/vote/{id}/vote")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<InteractionVOs.VoteRecordVO> vote(@PathVariable Long id,
                                     @Valid @RequestBody VoteCastDTO dto,
                                     Authentication auth,
                                     HttpServletRequest request) {
        VoteRecord record = dto.toEntity();
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success("投票成功",
                InteractionVOs.VoteRecordVO.from(voteService.vote(id, record, userId, request.getRemoteAddr(), request.getHeader("User-Agent"))));
    }

    /** 公开查询某个投票的实时结果统计 */
    @GetMapping("/vote/{id}/result")
    public ApiResponse<VoteResultVO> voteResult(@PathVariable Long id) {
        return ApiResponse.success(voteService.result(id));
    }

    /** 查询当前学生在某个投票中的投票记录 */
    @GetMapping("/vote/{id}/my")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<InteractionVOs.VoteRecordVO> myVote(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(InteractionVOs.VoteRecordVO.from(voteService.myVote(id, userId)));
    }

    // ===================== 抢答（教师 / 学生） =====================

    /** 教师发起抢答，创建即开放。 */
    @PostMapping("/rush")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<ClassroomActivityVOs.RushVO> createRush(@Valid @RequestBody RushCreateDTO dto,
                                                               Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success("抢答已发起", classroomActivityService.createRush(
                dto.getCourseId(), dto.getQuestion(), userId, auth));
    }

    /** 教师查看本课程抢答活动。 */
    @GetMapping("/rush/course/{courseId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<ClassroomActivityVOs.RushVO>> listRush(@PathVariable Long courseId,
                                                                  Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(classroomActivityService.listRushByCourse(courseId, userId, auth));
    }

    /** 学生查看本课程抢答活动。 */
    @GetMapping("/rush/course/{courseId}/student")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<List<ClassroomActivityVOs.RushVO>> listRushForStudent(@PathVariable Long courseId,
                                                                            Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(classroomActivityService.listRushForStudent(courseId, userId));
    }

    /** 学生抢答；首个条件更新成功者为胜者。 */
    @PostMapping("/rush/{id}/buzz")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<ClassroomActivityVOs.RushVO> buzz(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success("已抢答", classroomActivityService.buzz(id, userId));
    }

    /** 教师结束抢答。 */
    @PostMapping("/rush/{id}/close")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<ClassroomActivityVOs.RushVO> closeRush(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success("已结束", classroomActivityService.closeRush(id, userId, auth));
    }

    /** 教师按课程随机抽取一名在读学生。 */
    @GetMapping("/random-student")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<ClassroomActivityVOs.RandomStudentVO> randomStudent(@RequestParam Long courseId,
                                                                          Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(classroomActivityService.pickRandomStudent(courseId, userId, auth));
    }

    // ===================== 随堂练习（L1-05） =====================

    /** 教师从本课程题库选题发起随堂练习。 */
    @PostMapping("/quiz")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<ClassroomQuizVOs.ActivityVO> createQuiz(@Valid @RequestBody ClassroomQuizCreateDTO dto,
                                                               Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success("随堂练习已发起", classroomQuizService.create(
                dto.getCourseId(), dto.getTitle(), dto.getQuestionIds(),
                dto.getTimeLimitSeconds(), userId, auth));
    }

    /** 教师查看本课程随堂练习列表。 */
    @GetMapping("/quiz/course/{courseId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<ClassroomQuizVOs.ActivityVO>> listQuiz(@PathVariable Long courseId,
                                                                   Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(classroomQuizService.listByCourse(courseId, userId, auth));
    }

    /** 教师结束随堂练习；结束后成绩方案才会读取该活动。 */
    @PostMapping("/quiz/{id}/close")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<ClassroomQuizVOs.ActivityVO> closeQuiz(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success("随堂练习已结束", classroomQuizService.close(id, userId, auth));
    }

    /** 教师删除已结束的随堂练习（级联作答），并重算该课程总评。 */
    @DeleteMapping("/quiz/{id}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Void> deleteQuiz(@PathVariable Long id, Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        classroomQuizService.delete(id, userId, auth);
        return ApiResponse.success("已删除", null);
    }

    /** 教师查看关闭后的分数段、逐题正确率与未提交人数。 */
    @GetMapping("/quiz/{id}/distribution")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<ClassroomQuizVOs.DistributionVO> quizDistribution(@PathVariable Long id,
                                                                         Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(classroomQuizService.distribution(id, userId, auth));
    }

    /** 学生查看本课程随堂练习（未提交时不含答案）。 */
    @GetMapping("/quiz/course/{courseId}/student")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<List<ClassroomQuizVOs.StudentActivityVO>> listQuizForStudent(
            @PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(classroomQuizService.listForStudent(courseId, auth));
    }

    /** 学生提交随堂练习，服务端即时判分。 */
    @PostMapping("/quiz/{id}/submit")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<ClassroomQuizVOs.SubmitResultVO> submitQuiz(
            @PathVariable Long id, @Valid @RequestBody ClassroomQuizSubmitDTO dto, Authentication auth) {
        return ApiResponse.success("已提交", classroomQuizService.submit(
                id, dto.getAnswers(), dto.getTimeSpent(), auth));
    }
}

