package com.elaina.search.script.doctor;

/**
 * 脚本医生工具名。
 *
 * 工具名同时出现在工具声明、阶段白名单和提示词里，集中在这里避免任一处改名后
 * 另外两处静默失效。
 *
 * @author elaina
 */
public final class ScriptToolNames {

    public static final String LIST_SKILLS = "listSkills";

    public static final String READ_SKILL = "readSkill";

    public static final String INSPECT_PAGE = "inspectPage";

    public static final String RENDER_PAGE = "renderPage";

    public static final String FETCH_PAGE = "fetchPage";

    public static final String FETCH_JSON = "fetchJson";

    public static final String POST_JSON = "postJson";

    public static final String LIST_SCRIPT_CATALOG = "listScriptCatalog";

    public static final String READ_SCRIPT = "readScript";

    public static final String READ_SCRIPT_RANGE = "readScriptRange";

    public static final String GET_LATEST_FEEDBACK = "getLatestFeedback";

    private ScriptToolNames() {
    }
}
