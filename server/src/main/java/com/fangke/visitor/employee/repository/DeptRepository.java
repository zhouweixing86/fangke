package com.fangke.visitor.employee.repository;

import java.util.List;
import java.util.Optional;

public interface DeptRepository {

    /**
     * @param employeeCount 该部门下的**在职档案数**（不含「删除历史」里的员工）；删除部门前要先转移，
     *                      避免员工挂着不存在的部门
     */
    record Dept(Long id, String code, String name, Long parentId, int sortNo, long employeeCount) {
    }

    List<Dept> findAll();

    Optional<Dept> findById(Long id);

    Long findIdByCode(String code);

    /** 导入/表单不再填部门编码后，按部门名称（分类）匹配。默认返回空，测试替身可忽略。 */
    default Long findIdByName(String name) {
        return null;
    }

    /**
     * 部门编码不再由界面填写：新建时用它生成一个内部编码（仍然唯一、仍然可用旧导入模板匹配）。
     *
     * <p>默认返回空，测试替身可忽略；生产实现见 JdbcDeptRepository。
     */
    default String nextCode() {
        return null;
    }

    long insert(String code, String name, Long parentId, int sortNo);

    void update(Long id, String name, Long parentId, int sortNo);

    /** 逻辑删除：历史员工记录仍能读到部门名，不做物理删除。 */
    void softDelete(Long id);

    /**
     * 该部门下**已软删除（「删除历史」里）**的员工数。
     *
     * <p>不计入 {@link Dept#employeeCount()} 的界面显示（那些人在「在职名单」里看不到），
     * 但删除部门前要拦一下：历史员工仍挂着 dept_id，部门删掉后「恢复在职」会指向不存在的部门。
     * 默认 0，测试替身可忽略。
     */
    default long deletedEmployeeCount(Long deptId) {
        return 0L;
    }

    boolean existsCode(String code, Long excludeId);
}
