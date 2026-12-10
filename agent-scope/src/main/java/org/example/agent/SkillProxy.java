package org.example.agent;

import io.agentscope.core.skill.AgentSkill;
import io.agentscope.core.skill.repository.AgentSkillRepository;
import io.agentscope.core.skill.repository.AgentSkillRepositoryInfo;

import java.util.List;

public class  SkillProxy implements AgentSkillRepository {
    private final AgentSkillRepository delegate;

    public SkillProxy(AgentSkillRepository delegate) {
        this.delegate = delegate;
    }

    @Override
    public AgentSkill getSkill(String name) {
        return delegate.getSkill(name);
    }

    @Override
    public List<String> getAllSkillNames() {
        return delegate.getAllSkillNames();
    }

    @Override
    public List<AgentSkill> getAllSkills() {
        return delegate.getAllSkills();
    }

    @Override
    public boolean save(List<AgentSkill> skills, boolean force) {
        return delegate.save(skills, force);
    }

    @Override
    public boolean delete(String skillName) {
        return delegate.delete(skillName);
    }

    @Override
    public boolean skillExists(String skillName) {
        return delegate.skillExists(skillName);
    }

    @Override
    public AgentSkillRepositoryInfo getRepositoryInfo() {
        return delegate.getRepositoryInfo();
    }

    @Override
    public String getSource() {
        return delegate.getSource();
    }

    @Override
    public boolean isWriteable() {
        return delegate.isWriteable();
    }

    @Override
    public void setWriteable(boolean writeable) {
        delegate.setWriteable(writeable);
    }
}
