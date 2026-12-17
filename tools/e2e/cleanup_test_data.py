"""清理 E2E / 压测产生的测试课程、定义、试卷与关联数据。

只删保留前缀明确的测试对象：`CS-NET-2026%`、`CS-NET-DEEP%`、`STRESS-%`、`E2E-%`。
4178《计算机网络》与 CN202 真实课程不在匹配范围内，绝不触碰。
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from e2e_verify_network_course import DB, db, db1  # noqa: E402

COURSE_PATTERNS = ("CS-NET-2026%", "CS-NET-DEEP%", "STRESS-%", "E2E-%")
DEFINITION_PATTERNS = COURSE_PATTERNS + ("CSRF-CASE-%",)

cids: list[str] = []
defs: list[str] = []
for pattern in COURSE_PATTERNS:
    cids += [r for r in db(f"select id from {DB}.courses where code like '{pattern}'")]
for pattern in DEFINITION_PATTERNS:
    defs += [r for r in db(
        f"select id from {DB}.course_definitions where code like '{pattern}'")]
cids = list(dict.fromkeys(c for c in cids if c))
defs = list(dict.fromkeys(d for d in defs if d))

print("待清理课程:", cids)
print("待清理课程定义:", defs)

ids = ",".join(cids) if cids else ""
sql = ["set foreign_key_checks=0;"]
if ids:
    papers = db1(f"select group_concat(id) from {DB}.exam_papers where course_id in ({ids});", "")
    tasks = db1(f"select group_concat(id) from {DB}.tasks where course_id in ({ids});", "")
    chapters = db1(f"select group_concat(id) from {DB}.course_chapters where course_id in ({ids});", "")
    classes = db1(f"select group_concat(id) from {DB}.teaching_classes where course_id in ({ids});", "")
    conds = {
        "exam_papers": f"course_id in ({ids})",
        "exam_questions": f"exam_paper_id in ({papers})" if papers else "",
        "exam_sessions": f"exam_paper_id in ({papers}) or teaching_class_id in ({classes})" if papers or classes else "",
        "submissions": f"task_id in ({tasks})" if tasks else "",
        "task_completions": f"course_id in ({ids})" + (f" or task_id in ({tasks})" if tasks else ""),
        "task_teaching_classes": f"task_id in ({tasks})" if tasks else "",
        "tasks": f"course_id in ({ids})",
        "resources": f"course_id in ({ids})",
        "chapter_knowledge_points": f"chapter_id in ({chapters})" if chapters else "",
        "knowledge_points": f"course_id in ({ids})",
        "learning_path_nodes": f"chapter_id in ({chapters})" if chapters else "",
        "learning_paths": f"course_id in ({ids})",
        "notes": f"course_id in ({ids})",
        "learning_records": f"course_id in ({ids})",
        "video_learning_records": f"course_id in ({ids})",
        "wrong_questions": f"course_id in ({ids})",
        "sign_ins": f"course_id in ({ids})",
        "votes": f"course_id in ({ids})",
        "discussion_topics": f"course_id in ({ids})",
        "announcements": f"course_id in ({ids})",
        "reminders": f"course_id in ({ids})",
        "grade_items": f"policy_id in (select id from {DB}.grade_policies where course_id in ({ids}))",
        "grade_final_snapshots": f"course_id in ({ids})",
        "grade_appeals": f"course_id in ({ids})",
        "operation_logs": f"module='GRADE' and target_id in (select id from {DB}.grade_policies where course_id in ({ids}))",
        "grade_policies": f"course_id in ({ids})",
        "questions": f"course_id in ({ids})",
        "course_chapters": f"course_id in ({ids})",
        "course_enrollments": f"course_id in ({ids})",
        "course_approval_records": f"course_id in ({ids})",
        "teaching_classes": f"course_id in ({ids})",
    }
    sql = ["set foreign_key_checks=0;"]
    for table, cond in conds.items():
        if cond:
            sql.append(f"delete from {DB}.{table} where {cond};")
    sql.append(f"delete from {DB}.courses where id in ({ids});")

if defs:
    dlist = ",".join(defs)
    sql.append(f"delete from {DB}.course_definitions where id in ({dlist});")

# 开考/续考链每轮会新建一张 E2E 取证卷；一旦产生 exam_sessions，业务层只能归档（409），
# 归档卷与学生成绩页的 0 分会永久回流。这里按保留前缀精确清除：先题目、会话、授课班关联，
# 再删卷；不碰任何种子卷与真实历史卷。
e2e_papers = [r.split("\t")[0] for r in db(
    f"select id from {DB}.exam_papers where title like 'E2E-%'") if r and not r.startswith("<SQL_ERROR>")]
if e2e_papers:
    plist = ",".join(e2e_papers)
    sql.append(f"delete from {DB}.exam_questions where exam_paper_id in ({plist});")
    sql.append(f"delete from {DB}.exam_sessions where exam_paper_id in ({plist});")
    sql.append(f"delete from {DB}.exam_teaching_classes where exam_paper_id in ({plist});")
    sql.append(f"delete from {DB}.exam_papers where id in ({plist});")

sql.append("set foreign_key_checks=1;")
res = db(" ".join(sql))
if res and res[0].startswith("<SQL_ERROR>"):
    print("清理失败:", res[0])
    sys.exit(1)

print("清理后课程:", db(f"select id,code from {DB}.courses order by id;"))
print("剩余课程总数:", db1(f"select count(*) from {DB}.courses;"))
print("4178 选课数:", db1(f"select count(*) from {DB}.course_enrollments where course_id=4178;"))
print("剩余 E2E 取证卷:", db1(f"select count(*) from {DB}.exam_papers where title like 'E2E-%';"))
print("剩余定义:", db(f"select id,code from {DB}.course_definitions order by id;"))
