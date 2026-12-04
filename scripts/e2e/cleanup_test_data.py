"""清理 E2E 产生的测试课程与关联数据。

只删 code 以 CS-NET-2026 开头的课程实例及本次生成的课程定义，
7718/4178《计算机网络》示范课不在匹配范围内，绝不触碰。
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from e2e_verify_network_course import DB, db, db1  # noqa: E402

TEST_CODE = "CS-NET-2026%"

cids = [r for r in db(f"select id from {DB}.courses where code like '{TEST_CODE}'")]
defs = [r for r in db(
    f"select id from {DB}.course_definitions where code like '{TEST_CODE}'")]
defs = list({d for d in defs if d})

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
        "grade_policies": f"course_id in ({ids})",
        "questions": f"course_id in ({ids})",
        "course_chapters": f"course_id in ({ids})",
        "course_enrollments": f"course_id in ({ids})",
        "course_approval_records": f"course_id in ({ids})",
        "teaching_classes": f"course_id in ({ids})",
    }
    sql = ["set foreign_key_checks=0;"]
    sql = ["set foreign_key_checks=0;"]
    for table, cond in conds.items():
        if cond:
            sql.append(f"delete from {DB}.{table} where {cond};")
    sql.append(f"delete from {DB}.courses where id in ({ids});")

if defs:
    dlist = ",".join(defs)
    sql.append(f"delete from {DB}.course_definitions where id in ({dlist});")

sql.append("set foreign_key_checks=1;")
res = db(" ".join(sql))
if res and res[0].startswith("<SQL_ERROR>"):
    print("清理失败:", res[0])
    sys.exit(1)

print("清理后课程:", db(f"select id,code from {DB}.courses where code like '{TEST_CODE}';"))
print("剩余课程总数:", db1(f"select count(*) from {DB}.courses;"))
print("4178 选课数:", db1(f"select count(*) from {DB}.course_enrollments where course_id=4178;"))
print("剩余定义:", db(f"select id,code from {DB}.course_definitions order by id;"))
